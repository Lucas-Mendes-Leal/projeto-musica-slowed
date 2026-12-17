package com.slowcore.studio.playlist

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

class YouTubeDownloadMetadataTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun readMetadataExtractsFieldsWithFallbacksAndHandlesMissingOrCorruptInfoJson() {
        val dir = tempFolder.newFolder("meta_valid")
        val syntheticChannelId = "UC0123456789abcdefghijkl"
        File(dir, "audio.info.json").writeText(
            JSONObject().apply {
                put("title", "Faixa Exemplo [Official Audio]")
                put("channel", JSONObject.NULL)
                put("uploader", "Canal Exemplo")
                put("duration", 215.7)
                put("thumbnail", "https://i.ytimg.com/vi/abc12345678/hqdefault.jpg")
                put("channel_id", syntheticChannelId)
                put("abr", 0)
                put("tbr", 192.4)
            }.toString(),
            Charsets.UTF_8,
        )

        val parsed = YouTubeDownloadMetadata.readMetadata(dir, "Fallback Título", "abc12345678")
        assertEquals("Faixa Exemplo [Official Audio]", parsed.title)
        assertEquals("Canal Exemplo", parsed.author)
        assertEquals(215, parsed.durationSeconds)
        assertEquals(192, parsed.audioBitrateKbps)
        assertEquals(syntheticChannelId, parsed.channelId)

        // abr positivo tem prioridade sobre tbr
        File(dir, "audio.info.json").writeText(
            """{"title":"Som B","artist":"Artista B","abr":256.8,"tbr":128.0}""",
            Charsets.UTF_8,
        )
        val withAbr = YouTubeDownloadMetadata.readMetadata(dir, "Fallback", "abc12345678")
        assertEquals("Artista B", withAbr.author)
        assertEquals(256, withAbr.audioBitrateKbps)

        // JSON corrompido cai para fallback seguro sem lancar excecao
        File(dir, "audio.info.json").writeText("{quebrado", Charsets.UTF_8)
        val corruptFallback = YouTubeDownloadMetadata.readMetadata(dir, "  Nome Seguro  ", "abc12345678")
        assertEquals("Nome Seguro", corruptFallback.title)
        assertEquals(0, corruptFallback.durationSeconds)
        assertEquals(0, corruptFallback.audioBitrateKbps)

        // Sem info.json tambem usa fallback seguro
        val emptyDir = tempFolder.newFolder("meta_empty")
        val missingFallback = YouTubeDownloadMetadata.readMetadata(emptyDir, "", "abc12345678")
        assertEquals("YouTube (abc12345678)", missingFallback.title)
    }

    @Test
    fun findDownloadedAudioSaveLocalThumbnailCleanTempAndResolveMimeType() {
        val tempDir = tempFolder.newFolder("dl_temp")
        val rootDir = tempFolder.newFolder("dl_root")

        // Ignora nao-audio (.info.json, .vtt, .jpg) e prioriza audio.opus > audio.m4a > maior
        File(tempDir, "audio.info.json").writeText("{}", Charsets.UTF_8)
        File(tempDir, "audio.pt.vtt").writeText("WEBVTT", Charsets.UTF_8)
        File(tempDir, "extra.mp3").writeBytes(ByteArray(500))
        val m4a = File(tempDir, "audio.m4a").apply { writeBytes(ByteArray(64)) }
        assertEquals(m4a, YouTubeDownloadMetadata.findDownloadedAudioFile(tempDir))

        val opus = File(tempDir, "audio.opus").apply { writeBytes(ByteArray(32)) }
        assertEquals(opus, YouTubeDownloadMetadata.findDownloadedAudioFile(tempDir))

        // Salva thumbnail local offline sem depender de rede
        File(tempDir, "thumb_small.jpg").writeBytes(byteArrayOf(1, 2, 3))
        File(tempDir, "thumb_big.webp").writeBytes(byteArrayOf(10, 20, 30, 40, 50))
        val savedThumbName = YouTubeDownloadMetadata.saveThumbnailOffline(
            tempDir = tempDir,
            rootDir = rootDir,
            videoId = "vid12345678",
            fallbackUrl = "",
        )
        assertEquals("thumb_vid12345678.webp", savedThumbName)
        val savedThumbFile = File(rootDir, savedThumbName)
        assertTrue(savedThumbFile.isFile)
        assertEquals(5L, savedThumbFile.length())

        // cleanTempAudioArtifacts remove arquivos mas preserva subpastas se existirem
        val nested = File(tempDir, "nested").apply { mkdirs() }
        YouTubeDownloadMetadata.cleanTempAudioArtifacts(tempDir)
        assertNull(YouTubeDownloadMetadata.findDownloadedAudioFile(tempDir))
        assertFalse(m4a.exists())
        assertTrue(nested.isDirectory)

        assertEquals("audio/ogg", YouTubeDownloadMetadata.mimeTypeForExtension("OPUS"))
        assertEquals("audio/mp4", YouTubeDownloadMetadata.mimeTypeForExtension("m4a"))
        assertEquals("audio/flac", YouTubeDownloadMetadata.mimeTypeForExtension("flac"))
        assertNotNull(YouTubeDownloadMetadata.mimeTypeForExtension("unknown"))
    }
}
