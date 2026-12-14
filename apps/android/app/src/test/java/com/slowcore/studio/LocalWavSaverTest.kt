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
import java.io.ByteArrayInputStream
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

    @Test
    fun validatesWavMagicHeaderAndBoundsAndLocksBridgeWritesToLocalSource() {
        assertNull(LocalWavSaver.decodeValidatedWavBase64(""))
        assertNull(LocalWavSaver.decodeValidatedWavBase64("%%%invalido%%%"))

        // Menor que 12 bytes deve ser recusado
        val shortBytes = Base64.getEncoder().encodeToString(byteArrayOf('R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(), 0, 0, 0, 0))
        assertNull(LocalWavSaver.decodeValidatedWavBase64(shortBytes))

        // PNG disfarçado de WAV não tem cabeçalho RIFF....WAVE
        val pngB64 = Base64.getEncoder().encodeToString(minimalPngBytes)
        assertNull(LocalWavSaver.decodeValidatedWavBase64(pngB64))

        // WAV mínimo válido (RIFF + 4 bytes de tamanho + WAVE)
        val validWav = byteArrayOf(
            'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
            0x24, 0x00, 0x00, 0x00,
            'W'.code.toByte(), 'A'.code.toByte(), 'V'.code.toByte(), 'E'.code.toByte(),
        )
        val validWavB64 = Base64.getEncoder().encodeToString(validWav)
        assertArrayEquals(validWav, LocalWavSaver.decodeValidatedWavBase64(validWavB64))
        assertArrayEquals(
            validWav,
            LocalWavSaver.decodeValidatedWavBase64("data:audio/wav;base64,$validWavB64"),
        )
        assertNull(LocalWavSaver.decodeValidatedWavBase64(validWavB64, maxBytes = 8))

        // Validação de JSON (vazio/limite)
        assertNull(LocalWavSaver.validateJsonTextBytes("   "))
        assertNotNull(LocalWavSaver.validateJsonTextBytes("""{"presets":[]}"""))
        assertNull(LocalWavSaver.validateJsonTextBytes("""{"presets":[1,2,3]}""", maxBytes = 8))

        // Trava de ponte JS para escrita de arquivos
        assertTrue(SlowCoreJsBridge.isLocalWriteAllowed(MainActivity.SOURCE_LOCAL))
        assertFalse(SlowCoreJsBridge.isLocalWriteAllowed(MainActivity.SOURCE_WEB))
        assertFalse(SlowCoreJsBridge.isLocalWriteAllowed("arbitrary"))
    }

    @Test
    fun preparesBoundedShareJsonFileSanitizingTraversalAndReadsUtf8WithinLimit() {
        val cacheDir = tempFolder.newFolder("backup_cache")
        val payload = """{"format":"slowcore-studio-backup","nota":"Acento ç ã é"}"""

        // Tentativa de path traversal e extensão faltando ficam presas em cache/shares/*.json
        val file = LocalWavSaver.prepareShareJsonFile(cacheDir, payload, "../../evil/meu-backup")
        assertNotNull(file)
        assertEquals("shares", file!!.parentFile?.name)
        assertEquals("meu-backup.json", file.name)
        assertEquals(payload, file.readText(Charsets.UTF_8))

        // Recusa payload acima do limite configurado
        assertNull(LocalWavSaver.prepareShareJsonFile(cacheDir, payload, "pequeno.json", maxBytes = 10))

        // Poda mantendo no máximo 5 arquivos em shares/
        for (i in 1..6) {
            Thread.sleep(15)
            assertNotNull(LocalWavSaver.prepareShareJsonFile(cacheDir, payload, "bkp-$i.json"))
        }
        assertEquals(5, File(cacheDir, "shares").listFiles().orEmpty().size)

        // readBoundedUtf8 aceita UTF-8 com acentos dentro do limite e recusa acima do teto
        val utf8Bytes = payload.toByteArray(Charsets.UTF_8)
        assertEquals(
            payload,
            LocalWavSaver.readBoundedUtf8(ByteArrayInputStream(utf8Bytes), maxBytes = utf8Bytes.size),
        )
        assertNull(
            LocalWavSaver.readBoundedUtf8(ByteArrayInputStream(utf8Bytes), maxBytes = utf8Bytes.size - 1),
        )
    }
}
