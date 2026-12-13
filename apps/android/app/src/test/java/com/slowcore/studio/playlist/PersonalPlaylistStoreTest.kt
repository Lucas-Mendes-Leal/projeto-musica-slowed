package com.slowcore.studio.playlist

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PersonalPlaylistStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createTrackFile(root: File, fileName: String, content: String = "audio"): File {
        return File(root, fileName).apply { writeText(content) }
    }

    private fun sampleTrack(
        id: String,
        videoId: String,
        title: String,
        fileName: String,
        thumbnailFileName: String = "",
        audioBitrateKbps: Int = 0,
    ): PersonalPlaylistTrack {
        return PersonalPlaylistTrack(
            id = id,
            title = title,
            author = "Canal Teste",
            durationSeconds = 185,
            sourceUrl = "https://www.youtube.com/watch?v=$videoId",
            videoId = videoId,
            fileName = fileName,
            mimeType = "audio/mp4",
            sizeBytes = 5,
            addedAtMs = 1_700_000_000_000L,
            thumbnailFileName = thumbnailFileName,
            audioBitrateKbps = audioBitrateKbps,
        )
    }

    @Test
    fun persistsTracksAcrossInstancesAndSkipsMissingFiles() {
        val root = tempFolder.newFolder("playlist")
        createTrackFile(root, "yt_vid001.m4a", "12345678")
        createTrackFile(root, "thumb_vid001.jpg", "img")
        createTrackFile(root, "yt_vid002.m4a", "1234")

        val store = PersonalPlaylistStore(root)
        store.addOrUpdate(sampleTrack("yt-vid001", "vid001", "Faixa Um", "yt_vid001.m4a", "thumb_vid001.jpg", 128))
        store.addOrUpdate(sampleTrack("yt-vid002", "vid002", "Faixa Dois", "yt_vid002.m4a"))
        // Nao tem arquivo em disco -> deve ser ignorada ao listar
        store.addOrUpdate(sampleTrack("yt-missing", "missing", "Sem Arquivo", "yt_missing.m4a"))

        val reloaded = PersonalPlaylistStore(root)
        val tracks = reloaded.list()
        assertEquals(2, tracks.size)
        assertEquals("Faixa Um", tracks[0].title)
        assertEquals(8L, tracks[0].sizeBytes)
        assertEquals("thumb_vid001.jpg", tracks[0].thumbnailFileName)
        assertEquals(128, tracks[0].audioBitrateKbps)
        assertEquals(0, tracks[1].audioBitrateKbps)
        assertNotNull(reloaded.findByVideoId("vid002"))
        assertNull(reloaded.findByVideoId("missing"))

        val json = JSONArray(reloaded.toJsonArrayString())
        assertEquals(2, json.length())
        assertEquals(
            "${PersonalPlaylistStore.PLAYLIST_URL_PREFIX}yt_vid001.m4a",
            json.getJSONObject(0).getString("audioUrl"),
        )
        assertEquals(
            "${PersonalPlaylistStore.PLAYLIST_URL_PREFIX}thumb_vid001.jpg",
            json.getJSONObject(0).getString("thumbnailUrl"),
        )
        assertEquals(128, json.getJSONObject(0).getInt("audioBitrateKbps"))
        assertEquals("", json.getJSONObject(1).getString("thumbnailUrl"))
    }

    @Test
    fun reordersRemovesAndCleansTempDirectoriesSafely() {
        val root = tempFolder.newFolder("playlist_ops")
        val file1 = createTrackFile(root, "yt_aaa111.m4a")
        val thumb1 = createTrackFile(root, "thumb_aaa111.jpg")
        val file2 = createTrackFile(root, "yt_bbb222.m4a")
        val staleTmp = File(root, "tmp_old_dl").apply {
            mkdirs()
            File(this, "part.webm").writeText("partial")
        }

        val store = PersonalPlaylistStore(root)
        store.cleanupStaleTempDirs()
        assertFalse(staleTmp.exists())

        store.addOrUpdate(sampleTrack("yt-aaa111", "aaa111", "Primeira", "yt_aaa111.m4a", "thumb_aaa111.jpg"))
        store.addOrUpdate(sampleTrack("yt-bbb222", "bbb222", "Segunda", "yt_bbb222.m4a"))

        val moved = store.move("yt-bbb222", -1)
        assertEquals(listOf("yt-bbb222", "yt-aaa111"), moved.map { it.id })

        assertTrue(store.remove("yt-aaa111"))
        assertFalse(file1.exists())
        assertFalse(thumb1.exists())
        assertTrue(file2.exists())
        assertEquals(1, store.list().size)
    }
}
