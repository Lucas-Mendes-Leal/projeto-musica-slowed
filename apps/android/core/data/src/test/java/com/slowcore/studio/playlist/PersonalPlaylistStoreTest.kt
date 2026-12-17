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

    @Test
    fun recoversFromBackupWhenPlaylistJsonIsCorruptedAndArchivesBadFileWithoutBackup() {
        val root = tempFolder.newFolder("playlist_backup")
        createTrackFile(root, "yt_a1.m4a", "audio1")
        createTrackFile(root, "yt_a2.m4a", "audio2")

        val store = PersonalPlaylistStore(root)
        store.addOrUpdate(sampleTrack("yt-a1", "a1", "Primeira", "yt_a1.m4a"))
        store.addOrUpdate(sampleTrack("yt-a2", "a2", "Segunda", "yt_a2.m4a"))

        val mainFile = File(root, "playlist.json")
        val bakFile = File(root, "playlist.json.bak")
        assertTrue(mainFile.isFile)
        assertTrue(bakFile.isFile)

        // Simula queda no meio da escrita corrompendo playlist.json
        mainFile.writeText("{json quebrado", Charsets.UTF_8)

        val recovered = PersonalPlaylistStore(root).list()
        assertEquals(listOf("yt-a1"), recovered.map { it.id })
        // O arquivo principal também foi restaurado com o backup válido
        assertEquals("yt-a1", PersonalPlaylistStore(root).list().single().id)

        // Sem backup válido, a escrita seguinte guarda o conteúdo corrompido em .corrupt
        val isolated = tempFolder.newFolder("playlist_corrupt_only")
        createTrackFile(isolated, "yt_b1.m4a", "audioB")
        val corruptMain = File(isolated, "playlist.json")
        corruptMain.writeText("lixo-ilegivel", Charsets.UTF_8)

        val freshStore = PersonalPlaylistStore(isolated)
        assertTrue(freshStore.list().isEmpty())
        freshStore.addOrUpdate(sampleTrack("yt-b1", "b1", "Salva Depois", "yt_b1.m4a"))

        val archived = File(isolated, "playlist.json.corrupt")
        assertTrue(archived.isFile)
        assertEquals("lixo-ilegivel", archived.readText(Charsets.UTF_8))
        assertEquals(listOf("yt-b1"), freshStore.list().map { it.id })
    }

    @Test
    fun persistsTracksWithoutVideoIdUsingContentHashAndAvoidsCollisions() {
        val root = tempFolder.newFolder("local_device_tracks")
        createTrackFile(root, "local_111.mp3", "audio-local-1")
        createTrackFile(root, "local_222.m4a", "audio-local-2")

        val store = PersonalPlaylistStore(root)
        store.addOrUpdate(
            PersonalPlaylistTrack(
                id = "local-111",
                title = "Faixa Celular Um",
                author = "Artista Local",
                durationSeconds = 140,
                sourceUrl = "",
                videoId = "",
                fileName = "local_111.mp3",
                mimeType = "audio/mpeg",
                sizeBytes = 13,
                addedAtMs = 1_000L,
                contentHash = "aaaa1111bbbb2222",
            ),
        )
        store.addOrUpdate(
            PersonalPlaylistTrack(
                id = "local-222",
                title = "Faixa Celular Dois",
                author = "",
                durationSeconds = 95,
                sourceUrl = "",
                videoId = "",
                fileName = "local_222.m4a",
                mimeType = "audio/mp4",
                sizeBytes = 13,
                addedAtMs = 2_000L,
                contentHash = "cccc3333dddd4444",
            ),
        )

        val reloaded = PersonalPlaylistStore(root)
        val list = reloaded.list()
        assertEquals(2, list.size)
        assertNotNull(reloaded.findByContentHash("AAAA1111BBBB2222"))
        assertNull(reloaded.findByVideoId(""))

        val json = JSONArray(reloaded.toJsonArrayString())
        assertEquals(2, json.length())
        assertEquals("", json.getJSONObject(0).getString("videoId"))
        assertEquals("aaaa1111bbbb2222", json.getJSONObject(0).getString("contentHash"))
    }
}
