package com.slowcore.studio.storage

import com.slowcore.studio.playlist.LyricsStore
import com.slowcore.studio.playlist.PersonalPlaylistStore
import com.slowcore.studio.playlist.PersonalPlaylistTrack
import com.slowcore.studio.playlist.PlayHistoryStore
import com.slowcore.studio.playlist.PlaylistCollectionStore
import com.slowcore.studio.playlist.PlaylistEffect
import com.slowcore.studio.playlist.SavedRadioStore
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.TimeZone

class LocalBackupArchiveTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class Harness(val rootDir: File, fixedNowMs: Long = 1_797_000_000_000L) {
        val trackStore = PersonalPlaylistStore(rootDir)
        val playlistStore = PlaylistCollectionStore(rootDir, clock = { fixedNowMs })
        val historyStore = PlayHistoryStore(
            rootDir = rootDir,
            timeZone = TimeZone.getTimeZone("UTC"),
            nowMs = { fixedNowMs },
        )
        val lyricsStore = LyricsStore(rootDir)
        val radioStore = SavedRadioStore(rootDir, nowMs = { fixedNowMs })
        var customPresetsJson: String = "[]"
        var lyricsSettingsJson: String = """{"autoFetchOnDownload":false,"providerBaseUrl":"https://lrclib.net"}"""

        fun addTrack(track: PersonalPlaylistTrack): PersonalPlaylistTrack {
            File(rootDir, track.fileName).writeBytes(byteArrayOf(0x49, 0x44, 0x33, 0x03))
            trackStore.addOrUpdate(track)
            return track
        }

        val archive = LocalBackupArchive(
            listLocalTracks = { trackStore.list() },
            playlistStore = playlistStore,
            historyStore = historyStore,
            lyricsStore = lyricsStore,
            savedRadioStore = radioStore,
            loadCustomPresetsJson = { customPresetsJson },
            saveCustomPresetsJson = {
                customPresetsJson = it
                true
            },
            loadLyricsSettingsJson = { lyricsSettingsJson },
            saveLyricsSettingsJson = {
                lyricsSettingsJson = it
                true
            },
        )
    }

    private fun sampleTrack(
        id: String,
        title: String,
        author: String,
        videoId: String = "",
        contentHash: String = "",
    ): PersonalPlaylistTrack = PersonalPlaylistTrack(
        id = id,
        title = title,
        author = author,
        durationSeconds = 195,
        sourceUrl = if (videoId.isNotEmpty()) "https://music.youtube.com/watch?v=$videoId" else "",
        videoId = videoId,
        fileName = "$id.m4a",
        mimeType = "audio/mp4",
        sizeBytes = 2_048_000L,
        addedAtMs = 1_797_000_000_000L,
        contentHash = contentHash,
    )

    @Test
    fun exportsFullBackupWithoutCredentialsAndInspectCountsAllSections() {
        val h = Harness(tempFolder.newFolder("src_export"))
        val t1 = h.addTrack(sampleTrack("src-1", "Brisa Calma", "Banda Aurora", videoId = "vid_aurora_1", contentHash = "hashA1"))
        val t2 = h.addTrack(sampleTrack("src-2", "Noite de Verão", "Cantor Alfa", contentHash = "hashB2"))

        h.playlistStore.toggleFavorite(t1.id)
        val nightPlaylist = h.playlistStore.save(
            id = null,
            name = "Madrugada Fictícia",
            color = "#06B6D4",
            coverTrackId = t2.id,
            effect = PlaylistEffect(presetId = "slowed-reverb", ambiences = listOf("rain")),
        )!!
        h.playlistStore.setTracks(nightPlaylist.id, listOf(t1.id, t2.id))

        h.customPresetsJson = """[{"id":"custom-1","name":"Meu Slowed Suave","speed":0.84}]"""
        h.lyricsSettingsJson = """{"autoFetchOnDownload":true,"providerBaseUrl":"https://lrclib.net"}"""

        h.historyStore.recordPlay(t1.id, 1_797_000_000_000L)
        h.historyStore.recordPlay(t1.id, 1_797_000_050_000L)
        h.historyStore.recordListening(
            trackId = t1.id,
            trackTitle = t1.title,
            trackAuthor = t1.author,
            effectId = "slowed-reverb",
            effectLabel = "Slowed + Reverb",
            listenedSeconds = 140,
            incrementPlayCount = true,
            playedAtMs = 1_797_000_000_000L,
        )

        h.lyricsStore.saveRawJson(
            "track:${t1.id}",
            """{"version":1,"trackKey":"track:${t1.id}","title":"Brisa Calma","artist":"Banda Aurora","durationSeconds":195,"syncedLyrics":"[00:05.00]Verso fictício","plainLyrics":null,"source":"lrclib","offsetSeconds":0.0,"useDurationRatio":false,"savedAtMs":1797000001000}""",
        )

        h.radioStore.saveFromJson(
            """{"name":"Rádio Noturna","sourceUrl":"https://music.youtube.com/watch?v=vid_aurora_1","tracks":[{"title":"Brisa Calma","artist":"Banda Aurora","videoId":"vid_aurora_1"}]}""",
        )

        val rawBackup = h.archive.exportJson(
            appVersion = "0.19.0",
            studioPreferencesJson = """{"loudnessNormEnabled":false,"crossfade":{"enabled":true,"durationSeconds":6}}""",
            nowMs = 1_797_000_100_000L,
        )

        // Jamais inclui cookies, tokens ou senha no backup
        assertFalse(rawBackup.contains("cookie", ignoreCase = true))
        assertFalse(rawBackup.contains("SAPISID"))

        val preview = h.archive.inspect(rawBackup)
        assertTrue(preview.ok)
        assertEquals(LocalBackupArchive.FORMAT_ID, preview.format)
        assertEquals(LocalBackupArchive.SCHEMA_VERSION, preview.schemaVersion)
        assertEquals("0.19.0", preview.appVersion)
        assertEquals(2, preview.playlistsCount)
        assertEquals(1, preview.customPresetsCount)
        assertEquals(1, preview.playHistoryCount)
        assertEquals(1, preview.monthlyBucketsCount)
        assertEquals(1, preview.lyricsCount)
        assertEquals(1, preview.savedRadiosCount)
        assertEquals(2, preview.catalogTracksCount)
        assertEquals(2, preview.matchedLocalTracksCount)
        assertTrue(preview.hasStudioPreferences)
        assertTrue(preview.hasLyricsSettings)
    }

    @Test
    fun mergeRestoreIsIdempotentWhenAppliedTwiceOnSameDevice() {
        val h = Harness(tempFolder.newFolder("idempotent"))
        val t1 = h.addTrack(sampleTrack("trk-1", "Vento Sul", "Banda Aurora", videoId = "vid_1"))
        h.playlistStore.toggleFavorite(t1.id)
        val pl = h.playlistStore.save(null, "Viagem", "#10B981", t1.id, null)!!
        h.playlistStore.addTrack(pl.id, t1.id)
        h.customPresetsJson = """[{"id":"p-1","name":"Preset Demo"}]"""
        h.historyStore.recordPlay(t1.id, 1_797_000_000_000L)
        h.historyStore.recordListening(
            trackId = t1.id,
            trackTitle = t1.title,
            trackAuthor = t1.author,
            effectId = "daycore",
            effectLabel = "Daycore",
            listenedSeconds = 95,
            incrementPlayCount = true,
            playedAtMs = 1_797_000_000_000L,
        )
        h.lyricsStore.saveRawJson(
            "track:${t1.id}",
            """{"version":1,"trackKey":"track:${t1.id}","title":"Vento Sul","artist":"Banda Aurora","durationSeconds":180,"syncedLyrics":"[00:02.00]Linha 1","plainLyrics":null,"source":"manual","offsetSeconds":0.0,"useDurationRatio":false,"savedAtMs":1797000001000}""",
        )

        val backup = h.archive.exportJson("0.19.0")
        val first = h.archive.restore(backup, BackupRestoreMode.MERGE)
        val second = h.archive.restore(backup, BackupRestoreMode.MERGE)

        assertTrue(first.ok)
        assertTrue(second.ok)
        assertEquals(2, h.playlistStore.list().size)
        assertEquals(listOf(t1.id), h.playlistStore.findById(PlaylistCollectionStore.FAVORITES_ID)?.trackIds)
        assertEquals(listOf(t1.id), h.playlistStore.findById(pl.id)?.trackIds)
        assertEquals(1, JSONArray(h.customPresetsJson).length())
        assertEquals(1, h.historyStore.findByTrackId(t1.id)?.playCount)
        assertEquals(1, h.historyStore.monthlySnapshot().buckets.size)
        assertEquals(95L, h.historyStore.monthlySnapshot().buckets.first().listenedSeconds)
    }

    @Test
    fun mergeRemapsTrackIdsAcrossDevicesViaVideoIdAndContentHash() {
        val src = Harness(tempFolder.newFolder("src_device"))
        val srcTrack1 = src.addTrack(sampleTrack("src-a", "Chuva Fina", "Cantor Alfa", videoId = "yt_chuva_1"))
        val srcTrack2 = src.addTrack(sampleTrack("src-b", "Estrada Calma", "Banda Aurora", contentHash = "ABCDEF123456"))
        src.playlistStore.toggleFavorite(srcTrack1.id)
        val pl = src.playlistStore.save(
            id = null,
            name = "Fim de Tarde",
            color = "#8B5CF6",
            coverTrackId = srcTrack2.id,
            effect = PlaylistEffect("ultra-slowed", listOf("cassette")),
        )!!
        src.playlistStore.setTracks(pl.id, listOf(srcTrack1.id, srcTrack2.id))
        src.historyStore.recordPlay(srcTrack1.id, 1_797_000_000_000L)
        src.historyStore.recordListening(
            trackId = srcTrack2.id,
            trackTitle = srcTrack2.title,
            trackAuthor = srcTrack2.author,
            effectId = "ultra-slowed",
            effectLabel = "Ultra Slowed",
            listenedSeconds = 210,
            incrementPlayCount = true,
            playedAtMs = 1_797_000_000_000L,
        )
        src.lyricsStore.saveRawJson(
            "track:${srcTrack1.id}",
            """{"version":1,"trackKey":"track:${srcTrack1.id}","title":"Chuva Fina","artist":"Cantor Alfa","durationSeconds":195,"syncedLyrics":"[00:08.00]Verso remapeado","plainLyrics":null,"source":"lrclib","offsetSeconds":0.5,"useDurationRatio":false,"savedAtMs":1797000001000}""",
        )
        val backupJson = src.archive.exportJson("0.19.0")

        // Aparelho novo possui os mesmos áudios mas com IDs completamente diferentes
        val dst = Harness(tempFolder.newFolder("dst_device"))
        dst.addTrack(sampleTrack("dst-901", "Chuva Fina (copia)", "Cantor Alfa", videoId = "yt_chuva_1"))
        dst.addTrack(sampleTrack("dst-902", "Estrada Calma.mp3", "Banda Aurora", contentHash = "abcdef123456"))

        val preview = dst.archive.inspect(backupJson)
        assertTrue(preview.ok)
        assertEquals(2, preview.matchedLocalTracksCount)

        val restored = dst.archive.restore(backupJson, BackupRestoreMode.MERGE)
        assertTrue(restored.ok)
        assertEquals(2, restored.matchedLocalTracksCount)

        val fav = dst.playlistStore.findById(PlaylistCollectionStore.FAVORITES_ID)!!
        assertEquals(listOf("dst-901"), fav.trackIds)

        val dstPl = dst.playlistStore.findById(pl.id)!!
        assertEquals(listOf("dst-901", "dst-902"), dstPl.trackIds)
        assertEquals("dst-902", dstPl.coverTrackId)
        assertEquals("ultra-slowed", dstPl.effect?.presetId)

        assertEquals(1, dst.historyStore.findByTrackId("dst-901")?.playCount)
        assertEquals("dst-902", dst.historyStore.monthlySnapshot().buckets.first().trackId)

        val lyricRaw = dst.lyricsStore.loadRawJson("track:dst-901")
        assertTrue(lyricRaw.contains("Verso remapeado"))
        assertEquals("track:dst-901", JSONObject(lyricRaw).optString("trackKey"))
    }

    @Test
    fun replaceModeReplacesAllSectionsWhilePreservingDownloadedAudioTracks() {
        val h = Harness(tempFolder.newFolder("replace_mode"))
        h.addTrack(sampleTrack("local-1", "Som Preservado", "Artista Local", videoId = "vid_kept"))
        h.playlistStore.save(null, "Playlist Antiga", "#EF4444")
        h.customPresetsJson = """[{"id":"old-p","name":"Antigo"}]"""
        h.lyricsStore.saveRawJson(
            "track:obsolete",
            """{"version":1,"trackKey":"track:obsolete","title":"Antiga","artist":"A","durationSeconds":100,"syncedLyrics":null,"plainLyrics":"Velha","source":"manual","offsetSeconds":0.0,"useDurationRatio":false,"savedAtMs":1000}""",
        )
        h.radioStore.saveFromJson(
            """{"name":"Rádio Antiga","sourceUrl":"https://music.youtube.com/watch?v=old1","tracks":[{"title":"T","artist":"A","videoId":"old1"}]}""",
        )

        val src = Harness(tempFolder.newFolder("replace_src"))
        src.customPresetsJson = """[{"id":"new-p","name":"Novo Preset"}]"""
        src.playlistStore.save(null, "Playlist Nova", "#10B981")
        src.lyricsStore.saveRawJson(
            "track:nova",
            """{"version":1,"trackKey":"track:nova","title":"Nova","artist":"B","durationSeconds":150,"syncedLyrics":null,"plainLyrics":"Letra nova","source":"manual","offsetSeconds":0.0,"useDurationRatio":false,"savedAtMs":2000}""",
        )
        val rawBackup = src.archive.exportJson(
            appVersion = "0.19.0",
            studioPreferencesJson = """{"loudnessNormEnabled":true,"crossfade":{"enabled":true,"durationSeconds":8}}""",
        )

        val result = h.archive.restore(rawBackup, BackupRestoreMode.REPLACE)
        assertTrue(result.ok)
        assertNull(h.playlistStore.list().firstOrNull { it.name == "Playlist Antiga" })
        assertNotNull(h.playlistStore.list().firstOrNull { it.name == "Playlist Nova" })
        assertEquals("", h.lyricsStore.loadRawJson("track:obsolete"))
        assertTrue(h.lyricsStore.loadRawJson("track:nova").contains("Letra nova"))
        assertEquals(0, h.radioStore.list().size)
        assertTrue(h.customPresetsJson.contains("new-p"))
        assertFalse(h.customPresetsJson.contains("old-p"))
        assertEquals(true, result.studioPreferences?.optJSONObject("crossfade")?.optBoolean("enabled"))
        // Arquivos de áudio locais continuam intactos no PersonalPlaylistStore
        assertNotNull(h.trackStore.findById("local-1"))
    }

    @Test
    fun rejectsCorruptWrongFormatUnsupportedVersionAndOversizedWithoutModifyingStores() {
        val h = Harness(tempFolder.newFolder("rejects"))
        h.customPresetsJson = """[{"id":"safe-1","name":"Intacto"}]"""
        val existingPl = h.playlistStore.save(null, "Intacta", "#8B5CF6")!!

        val badJson = h.archive.restore("{invalido", BackupRestoreMode.REPLACE)
        assertFalse(badJson.ok)

        val wrongFormat = h.archive.inspect("""{"format":"outro-app","schemaVersion":1}""")
        assertFalse(wrongFormat.ok)

        val futureVersion = h.archive.restore(
            """{"format":"${LocalBackupArchive.FORMAT_ID}","schemaVersion":99}""",
            BackupRestoreMode.REPLACE,
        )
        assertFalse(futureVersion.ok)

        val oversized = buildString {
            append("""{"format":"${LocalBackupArchive.FORMAT_ID}","schemaVersion":1,"padding":"""")
            repeat(LocalBackupArchive.MAX_BACKUP_BYTES + 256) { append('a') }
            append("\"}")
        }
        val oversizedRes = h.archive.inspect(oversized)
        assertFalse(oversizedRes.ok)

        // Nenhum dado existente foi alterado pelas tentativas rejeitadas
        assertTrue(h.customPresetsJson.contains("safe-1"))
        assertNotNull(h.playlistStore.findById(existingPl.id))
    }

    @Test
    fun parsesRestoreModeStrictlyCaseInsensitive() {
        assertEquals(BackupRestoreMode.MERGE, LocalBackupArchive.parseRestoreMode("merge"))
        assertEquals(BackupRestoreMode.MERGE, LocalBackupArchive.parseRestoreMode(" MERGE "))
        assertEquals(BackupRestoreMode.REPLACE, LocalBackupArchive.parseRestoreMode("Replace"))
        assertNull(LocalBackupArchive.parseRestoreMode("apagar"))
        assertNull(LocalBackupArchive.parseRestoreMode(""))
        assertNull(LocalBackupArchive.parseRestoreMode(null))
    }
}
