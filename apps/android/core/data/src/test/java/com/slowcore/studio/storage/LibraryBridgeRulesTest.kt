package com.slowcore.studio.storage

import com.slowcore.studio.playlist.PersonalPlaylistStore
import com.slowcore.studio.playlist.PersonalPlaylistTrack
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryBridgeRulesTest {
    private fun track(id: String, file: String, thumb: String = "", hash: String = "", video: String = "", size: Long = 100) =
        PersonalPlaylistTrack(
            id = id, title = "Música $id", author = "", durationSeconds = 60, sourceUrl = "", videoId = video,
            fileName = file, mimeType = "audio/mp4", sizeBytes = size, addedAtMs = 1L, thumbnailFileName = thumb, contentHash = hash,
        )

    @Test
    fun onlyTheAudioAndCoverOfListedTracksCanBeServed() {
        val files = LibraryBridgeRules.servableFiles(
            listOf(track("a", "a.m4a", thumb = "a.jpg", hash = "h1"), track("b", "../segredo.txt", thumb = "pasta/b.jpg", video = "v2")),
        )
        assertEquals(setOf("a.m4a", "a.jpg"), files)
        assertFalse(LibraryBridgeRules.isPlainName(".."))
        assertFalse(LibraryBridgeRules.isPlainName(""))
        assertTrue(LibraryBridgeRules.isPlainName("Música (1).opus"))
    }

    @Test
    fun theSummaryCountsWhatIsAlreadyHereByIdContentOrVideo() {
        val old = listOf(
            track("a", "a.m4a", hash = "h1", size = 1000),
            track("b", "b.m4a", hash = "h2", size = 2000),
            track("c", "c.m4a", video = "v3", size = 3000),
            track("d", "d.m4a", hash = "h4", size = 4000),
        )
        val mine = listOf(track("a", "x.m4a", hash = "zz"), track("q", "q.m4a", hash = "h2"), track("r", "r.m4a", video = "v3"))
        val summary = LibraryBridgeRules.summarize(old, mine)
        assertEquals(LibraryBridgeRules.Summary(tracks = 4, bytes = 10_000, alreadyHere = 3, toCopy = 1, bytesToCopy = 4000), summary)
    }

    @Test
    fun theTrackListComesBackInTheSameFormat() {
        val raw = JSONArray().apply {
            put(org.json.JSONObject().put("id", "a").put("title", "Uma").put("fileName", "a.m4a").put("contentHash", "H1").put("sizeBytes", 5))
            put(org.json.JSONObject().put("id", "b").put("title", "Sem arquivo"))
        }.toString()
        val tracks = PersonalPlaylistStore.parseTracksJson(raw)!!
        assertEquals(listOf("a"), tracks.map { it.id })
        assertEquals("h1", tracks.single().contentHash)
        assertNull(PersonalPlaylistStore.parseTracksJson("não é json"))
    }
}
