package com.slowcore.nativo.discover

import com.slowcore.nativo.library.LibraryTrack
import com.slowcore.nativo.playback.EffectChoice
import com.slowcore.studio.playlist.ListenAgainTrack
import com.slowcore.studio.playlist.PersonalPlaylistTrack
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenAgainTest {
    private fun stored(id: String, author: String = "Banda", seconds: Int = 197) = PersonalPlaylistTrack(
        id = id, title = "Música $id", author = author, durationSeconds = seconds, sourceUrl = "", videoId = "",
        fileName = "$id.mp3", mimeType = "audio/mpeg", sizeBytes = 10, addedAtMs = 0, thumbnailFileName = "", contentHash = id,
    )

    private val now = TimeUnit.DAYS.toMillis(100)
    private fun heard(track: PersonalPlaylistTrack, plays: Int, daysAgo: Long) =
        ListenAgainTrack(track, plays, if (plays == 0) 0 else now - TimeUnit.DAYS.toMillis(daysAgo), neverPlayed = plays == 0)

    @Test
    fun saysHowLongTheSongIsStopped() {
        val a = stored("a")
        val b = stored("b", author = "", seconds = 0)
        val gone = stored("c")
        val tracks = listOf(a, b).map { LibraryTrack.from(it, File("/musicas")) }
        val shown = ListenAgain.of(listOf(heard(a, 3, 20), heard(gone, 1, 30), heard(b, 0, 0)), tracks, true, now)
        assertEquals(listOf("há 20 dias · 3x antes · Banda · 3:17", "Nunca tocada"), shown.items.map { it.subtitle })
        assertTrue(shown.hasHistory)
    }

    @Test
    fun keepsTheEffectNameOfTheOldApp() {
        assertEquals("slowed-reverb", EffectChoice("slowed-reverb").historyId)
        assertEquals("slowed-reverb+rain", EffectChoice("slowed-reverb", listOf("rain")).historyId)
        assertEquals("rain", EffectChoice().only("rain").historyId)
        assertEquals("custom:manual", EffectChoice("slowed-reverb").let { it.withCustom(it.settingsFor(null, null)) }.historyId)
    }
}
