package com.slowcore.studio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64

class LocalWavSaverTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // 1x1 PNG mínimo válido com cabeçalho mágico completo
    private val minimalPngBytes = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
        0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4.toByte(),
        0x89.toByte(), 0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41,
        0x54, 0x78, 0x9C.toByte(), 0x63, 0x00, 0x01, 0x00, 0x00,
        0x05, 0x00, 0x01, 0x0D, 0x0A, 0x2D, 0xB4.toByte(),
    )

    @Test
    fun rejectsCorruptNonPngOversizedAndAcceptsValidPngWithOrWithoutDataUrl() {
        assertNull(LocalWavSaver.decodeValidatedPngBase64(""))
        assertNull(LocalWavSaver.decodeValidatedPngBase64("%%%nao-eh-base64%%%"))

        // JPEG disfarçado não pode passar pela verificação de assinatura PNG
        val fakeJpg = Base64.getEncoder().encodeToString(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 1, 2, 3, 4))
        assertNull(LocalWavSaver.decodeValidatedPngBase64(fakeJpg))
        assertNull(LocalWavSaver.decodeValidatedPngBase64("data:image/png;base64,$fakeJpg"))

        // Arquivo maior que maxBytes configurado deve ser recusado
        val validRawB64 = Base64.getEncoder().encodeToString(minimalPngBytes)
        assertNull(LocalWavSaver.decodeValidatedPngBase64(validRawB64, maxBytes = 16))

        // PNG válido com e sem prefixo data URL
        val decodedRaw = LocalWavSaver.decodeValidatedPngBase64(validRawB64)
        assertNotNull(decodedRaw)
        assertArrayEquals(minimalPngBytes, decodedRaw)

        val decodedDataUrl = LocalWavSaver.decodeValidatedPngBase64("data:image/png;base64,$validRawB64")
        assertNotNull(decodedDataUrl)
        assertArrayEquals(minimalPngBytes, decodedDataUrl)
    }

    @Test
    fun sanitizesTraversalFilenamesAndPrunesOldShareFilesKeepingLatestFive() {
        val cacheDir = tempFolder.newFolder("cache")
        val validDataUrl = "data:image/png;base64," + Base64.getEncoder().encodeToString(minimalPngBytes)

        assertNull(LocalWavSaver.prepareSharePngFile(cacheDir, "invalido", "recap.png"))

        // Tentativa de path traversal ../../ deve ficar confinada a cache/shares/
        val sanitizedOut = LocalWavSaver.prepareSharePngFile(cacheDir, validDataUrl, "../../etc/passwd")
        assertNotNull(sanitizedOut)
        assertEquals("shares", sanitizedOut!!.parentFile?.name)
        assertEquals("passwd.png", sanitizedOut.name)
        assertTrue(sanitizedOut.exists())

        // Criar mais 6 arquivos -> diretório shares deve manter no máximo 5
        for (idx in 1..6) {
            Thread.sleep(15)
            val created = LocalWavSaver.prepareSharePngFile(cacheDir, validDataUrl, "recap-$idx.png")
            assertNotNull(created)
            assertArrayEquals(minimalPngBytes, created!!.readBytes())
        }

        val shareFiles = File(cacheDir, "shares").listFiles().orEmpty()
        assertEquals(5, shareFiles.size)
        assertFalse(shareFiles.any { it.name == "passwd.png" })
    }
}
