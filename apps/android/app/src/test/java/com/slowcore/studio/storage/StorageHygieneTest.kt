package com.slowcore.studio.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StorageHygieneTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun cleansOnlyExpiredTempEntriesWhilePreservingRecentTempAndRealPlaylistFiles() {
        val rootDir = tempFolder.newFolder("personal_playlist")
        val now = 2_000_000L
        val maxAge = 60_000L

        // Pasta e arquivo temporários expirados (simula morte do app durante download/importação)
        val staleTempDir = File(rootDir, "tmp_vid123_old").apply {
            mkdirs()
            File(this, "partial.part").writeText("partial")
            setLastModified(now - maxAge - 1_000L)
        }
        val staleTempFile = File(rootDir, "tmp_import_old").apply {
            writeText("orphan")
            setLastModified(now - maxAge)
        }

        // Pasta temporária recente ainda em andamento não pode ser apagada
        val activeTempDir = File(rootDir, "tmp_vid999_active").apply {
            mkdirs()
            File(this, "downloading.part").writeText("live")
            setLastModified(now - 5_000L)
        }

        // Arquivos reais da playlist (mesmo antigos) devem permanecer intactos
        val realTrack = File(rootDir, "track_abc.m4a").apply {
            writeText("audio")
            setLastModified(now - maxAge * 10)
        }
        val realJson = File(rootDir, "playlist.json").apply {
            writeText("[]")
            setLastModified(now - maxAge * 10)
        }
        val realBak = File(rootDir, "playlist.json.bak").apply {
            writeText("[]")
            setLastModified(now - maxAge * 10)
        }
        val realThumb = File(rootDir, "thumb_abc.webp").apply {
            writeText("thumb")
            setLastModified(now - maxAge * 10)
        }

        val removedCount = StorageHygiene.cleanupStaleTempEntries(
            rootDir = rootDir,
            nowMs = now,
            maxAgeMs = maxAge,
        )

        assertEquals(2, removedCount)
        assertFalse(staleTempDir.exists())
        assertFalse(staleTempFile.exists())
        assertTrue(activeTempDir.exists())
        assertTrue(File(activeTempDir, "downloading.part").exists())
        assertTrue(realTrack.exists())
        assertTrue(realJson.exists())
        assertTrue(realBak.exists())
        assertTrue(realThumb.exists())
    }

    @Test
    fun enforcesExactFreeSpaceBoundary() {
        val required = StorageHygiene.MIN_DOWNLOAD_FREE_BYTES
        assertFalse(StorageHygiene.hasEnoughFreeSpace(0L, required))
        assertFalse(StorageHygiene.hasEnoughFreeSpace(required - 1L, required))
        assertTrue(StorageHygiene.hasEnoughFreeSpace(required, required))
        assertTrue(StorageHygiene.hasEnoughFreeSpace(required + 1024L, required))
    }
}
