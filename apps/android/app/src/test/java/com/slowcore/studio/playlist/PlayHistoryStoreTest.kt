package com.slowcore.studio.playlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

class PlayHistoryStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sampleTrack(
        id: String,
        title: String,
        addedAtMs: Long,
        durationSeconds: Int = 180,
    ): PersonalPlaylistTrack =
        PersonalPlaylistTrack(
            id = id,
            title = title,
            author = "Artista Demo",
            durationSeconds = durationSeconds,
            sourceUrl = "",
            videoId = "",
            fileName = "$id.m4a",
            mimeType = "audio/mp4",
            sizeBytes = 1024L,
            addedAtMs = addedAtMs,
            contentHash = "hash-$id",
        )

    @Test
    fun countsPlayAfterThirtySecondsOrHalfDurationForShortTracks() {
        assertFalse(shouldCountPlay(0.0, 200.0))
        assertFalse(shouldCountPlay(29.9, 200.0))
        assertTrue(shouldCountPlay(30.0, 200.0))

        // Faixa curta (40 s): metade é 20 s
        assertFalse(shouldCountPlay(19.9, 40.0))
        assertTrue(shouldCountPlay(20.0, 40.0))

        // Duração desconhecida (0 s): exige 30 s
        assertFalse(shouldCountPlay(25.0, 0.0))
        assertTrue(shouldCountPlay(30.0, 0.0))
    }

    @Test
    fun persistsIncrementsClearsAndRecoversFromBackup() {
        val root = tempFolder.newFolder("history")
        var clock = 1_750_000_000_000L
        val store = PlayHistoryStore(root) { clock }

        assertEquals(emptyList<PlayHistoryEntry>(), store.list())

        val first = store.recordPlay("t-1")
        assertNotNull(first)
        assertEquals(1, first!!.playCount)
        assertEquals(clock, first.lastPlayedAtMs)

        clock += 60_000L
        val second = store.recordPlay("t-1")
        assertEquals(2, second!!.playCount)
        assertEquals(clock, second.lastPlayedAtMs)

        // Atualiza para ter backup válido (t-1 com 2x) e depois corrompe o arquivo principal
        store.recordPlay("t-2")
        File(root, PlayHistoryStore.FILE_NAME).writeText("{corrompido")

        val reloaded = PlayHistoryStore(root)
        val recovered = reloaded.list()
        assertTrue(reloaded.lastRecoveredFromBackup)
        assertEquals(2, recovered.find { it.trackId == "t-1" }?.playCount)

        reloaded.recordPlay("t-2")
        assertTrue(reloaded.removeTrack("t-2"))
        assertNull(reloaded.findByTrackId("t-2"))

        reloaded.clear()
        assertEquals(emptyList<PlayHistoryEntry>(), reloaded.list())
    }

    @Test
    fun listenAgainRanksStaleMostPlayedFirstThenNeverPlayedAndExcludesRecent() {
        val root = tempFolder.newFolder("listen-again")
        val nowMs = 1_760_000_000_000L
        val dayMs = TimeUnit.DAYS.toMillis(1)
        val store = PlayHistoryStore(root) { nowMs }

        val tStaleTop = sampleTrack("t-top", "Mais Tocada Antiga", addedAtMs = nowMs - 40 * dayMs)
        val tStaleOne = sampleTrack("t-one", "Menos Tocada Antiga", addedAtMs = nowMs - 30 * dayMs)
        val tRecent = sampleTrack("t-recent", "Tocada Ontem", addedAtMs = nowMs - 20 * dayMs)
        val tNeverNew = sampleTrack("t-never-new", "Baixada Nova", addedAtMs = nowMs - 1 * dayMs)
        val tNeverOld = sampleTrack("t-never-old", "Baixada Antiga", addedAtMs = nowMs - 5 * dayMs)

        // 5 reproduções há 20 dias -> entra em primeiro
        repeat(5) {
            store.recordPlay("t-top", playedAtMs = nowMs - 20 * dayMs)
        }
        // 2 reproduções há 15 dias -> entra depois da de 5x
        repeat(2) {
            store.recordPlay("t-one", playedAtMs = nowMs - 15 * dayMs)
        }
        // 10 reproduções há 3 dias (< 14 dias) -> excluída de Ouvir de novo
        repeat(10) {
            store.recordPlay("t-recent", playedAtMs = nowMs - 3 * dayMs)
        }

        val ranked = store.listenAgain(
            tracks = listOf(tRecent, tNeverOld, tStaleOne, tNeverNew, tStaleTop),
            nowMsOverride = nowMs,
        )

        assertEquals(
            listOf("t-top", "t-one", "t-never-new", "t-never-old"),
            ranked.map { it.track.id },
        )
        assertFalse(ranked[0].neverPlayed)
        assertEquals(5, ranked[0].playCount)
        assertTrue(ranked[2].neverPlayed)
        assertEquals(0, ranked[2].playCount)
    }
}
