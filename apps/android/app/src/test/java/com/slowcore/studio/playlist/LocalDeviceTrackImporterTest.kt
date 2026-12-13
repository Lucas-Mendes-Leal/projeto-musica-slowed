package com.slowcore.studio.playlist

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalDeviceTrackImporterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun derivesCleanTitlesExtensionsAndImageFormats() {
        assertEquals("Batida Sintetica", LocalDeviceTrackImporter.fallbackTitleFromDisplayName("Batida_Sintetica.mp3"))
        assertEquals("Áudio do celular", LocalDeviceTrackImporter.fallbackTitleFromDisplayName("   "))
        assertEquals("flac", LocalDeviceTrackImporter.safeAudioExtension("faixa.FLAC", "application/octet-stream"))
        assertEquals("mp3", LocalDeviceTrackImporter.safeAudioExtension("sem_extensao", "audio/mpeg"))
        assertEquals("png", LocalDeviceTrackImporter.detectImageExtension(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)))
        assertEquals("jpg", LocalDeviceTrackImporter.detectImageExtension(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())))
    }

    @Test
    fun importsDistinctFilesWithoutVideoIdExtractsCoverAndDeduplicatesByContentHash() {
        val root = tempFolder.newFolder("imported_audio")
        val store = PersonalPlaylistStore(root)

        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2)
        val tmp1 = tempFolder.newFile("pick1.tmp").apply { writeBytes("conteudo-audio-alpha".toByteArray()) }

        val first = LocalDeviceTrackImporter.importPreparedFile(
            store = store,
            rootDir = root,
            tempFile = tmp1,
            displayName = "Minha_Faixa_Local.mp3",
            mimeType = "audio/mpeg",
            metadata = LocalDeviceTrackImporter.ImportedMetadata(
                title = "Melodia do Aparelho",
                author = "Artista Exemplo",
                durationSeconds = 205,
                audioBitrateKbps = 320,
                embeddedArt = pngBytes,
            ),
            nowMs = 1_700_000_000_000L,
        )

        assertTrue(first is LocalDeviceTrackImporter.ImportOutcome.Added)
        val added1 = (first as LocalDeviceTrackImporter.ImportOutcome.Added).track
        assertFalse(tmp1.exists())
        assertEquals("", added1.videoId)
        assertTrue(added1.id.startsWith("local-"))
        assertTrue(added1.contentHash.length == 64)
        assertEquals("Melodia do Aparelho", added1.title)
        assertEquals("Artista Exemplo", added1.author)
        assertTrue(added1.thumbnailFileName.endsWith(".png"))
        assertTrue(File(root, added1.fileName).isFile)
        assertTrue(File(root, added1.thumbnailFileName).isFile)

        // Mesmo conteúdo com outro nome deve retornar Duplicate sem criar outro arquivo
        val dupTmp = tempFolder.newFile("pick1_copia.tmp").apply { writeBytes("conteudo-audio-alpha".toByteArray()) }
        val dupOutcome = LocalDeviceTrackImporter.importPreparedFile(
            store = store,
            rootDir = root,
            tempFile = dupTmp,
            displayName = "Copia_Mesmo_Audio.mp3",
            mimeType = "audio/mpeg",
            metadata = LocalDeviceTrackImporter.ImportedMetadata(),
            nowMs = 1_700_000_001_000L,
        )
        assertTrue(dupOutcome is LocalDeviceTrackImporter.ImportOutcome.Duplicate)
        assertEquals(added1.id, (dupOutcome as LocalDeviceTrackImporter.ImportOutcome.Duplicate).track.id)
        assertFalse(dupTmp.exists())

        // Segundo arquivo diferente também sem videoId não colide
        val tmp2 = tempFolder.newFile("pick2.tmp").apply { writeBytes("conteudo-audio-beta".toByteArray()) }
        val second = LocalDeviceTrackImporter.importPreparedFile(
            store = store,
            rootDir = root,
            tempFile = tmp2,
            displayName = "Instrumental_Calmo.wav",
            mimeType = "audio/wav",
            metadata = LocalDeviceTrackImporter.ImportedMetadata(durationSeconds = 98),
            nowMs = 1_700_000_002_000L,
        )
        assertTrue(second is LocalDeviceTrackImporter.ImportOutcome.Added)
        val list = PersonalPlaylistStore(root).list()
        assertEquals(2, list.size)
        assertEquals("Instrumental Calmo", list[1].title)
    }
}
