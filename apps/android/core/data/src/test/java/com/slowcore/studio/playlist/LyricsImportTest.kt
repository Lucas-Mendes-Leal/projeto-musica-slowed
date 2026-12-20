package com.slowcore.studio.playlist

import java.io.File
import java.io.FileInputStream
import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** N5.4c: legendas convertidas e letras embutidas iguais às do app antigo. Os casos saem do `lyricsFilesReference.test.ts`. */
class LyricsImportTest {
    @get:Rule val folder = TemporaryFolder()

    private val reference = JSONObject(File("../../../../packages/audio-reference/reference/lyrics-files.json").readText())

    private fun each(name: String, check: (JSONObject) -> Unit): Int {
        val cases = reference.getJSONArray(name)
        for (i in 0 until cases.length()) check(cases.getJSONObject(i))
        return cases.length()
    }

    private fun JSONObject.textOrNull(name: String) = if (isNull(name)) null else getString(name)

    private fun readEmbedded(bytes: ByteArray): LyricsContent? {
        val file = folder.newFile().apply { writeBytes(bytes) }
        return FileInputStream(file).use { EmbeddedLyrics.read(it.channel) }
    }

    @Test
    fun convertsTheSameSubtitles() {
        val total = each("subtitles") { c -> assertEquals(c.getString("name"), c.getString("lrc"), YouTubeSubtitleParser.vttOrSrtToLrc(c.getString("raw"))) }
        assertEquals(10, total)
    }

    @Test
    fun readsTheSameEmbeddedLyrics() {
        val total = each("embedded") { c ->
            val name = c.getString("name")
            val bytes = Base64.getDecoder().decode(c.getString("base64"))
            val expected = if (c.isNull("found")) null else c.getJSONObject("found").run { LyricsContent(textOrNull("syncedLyrics"), textOrNull("plainLyrics")) }
            assertEquals(name, expected, readEmbedded(bytes))
            // cortado em qualquer ponto: pode não achar, mas não quebra
            for (cut in bytes.indices step 7) readEmbedded(bytes.copyOf(cut))
        }
        assertTrue("$total", total >= 18)
    }

    @Test
    fun findsTheIndexAtTheEndOfTheSong() {
        fun atom(name: String, body: ByteArray) = byteArrayOf(0, 0, ((body.size + 8) shr 8).toByte(), (body.size + 8).toByte()) + name.toByteArray(Charsets.ISO_8859_1) + body
        val lyric = atom("\u00A9lyr", atom("data", ByteArray(8) + "Só texto".toByteArray()))
        val song = atom("ftyp", ByteArray(4)) + atom("mdat", ByteArray(9000)) + atom("moov", atom("udta", lyric))
        assertEquals(LyricsContent(null, "Só texto"), readEmbedded(song))
        assertNull("dentro do som não conta", readEmbedded(atom("ftyp", ByteArray(4)) + atom("mdat", lyric)))
    }

    @Test
    fun readsTextFromOtherPrograms() {
        val text = "Coração"
        for (charset in listOf("UTF-8", "windows-1252")) assertEquals(text, LyricsImport.decode(text.toByteArray(charset(charset))))
        assertEquals(text, LyricsImport.decode(byteArrayOf(-1, -2) + text.toByteArray(Charsets.UTF_16LE)))
        assertEquals(text, LyricsImport.decode(byteArrayOf(-2, -1) + text.toByteArray(Charsets.UTF_16BE)))
        assertNull("uma foto ou uma música", LyricsImport.decode(byteArrayOf(1, 2, 0, 0, 5)))
        assertEquals("", LyricsImport.decode(ByteArray(0)))
        assertArrayEquals(arrayOf("[00:01.00]Oi", "Oi"), LyricsImport.fromFile("\uFEFF1\n00:00:01,000 --> 00:00:02,000\nOi\n")!!.run { arrayOf(syncedLyrics, plainLyrics) })
        assertNull(LyricsImport.fromFile(" \n\uFEFF"))
        assertEquals(LyricsContent(null, "a\nb"), LyricsImport.fromText(" a\nb\n"))
    }

    @Test
    fun keepsTheTimingOnlyWhenItIsTheSameLyric() {
        fun times(vararg s: Int) = LyricsText.parse(s.joinToString("\n") { "[00:%02d.00]linha".format(it) })
        assertTrue(LyricsImport.isSameTiming(times(1, 5, 9), times(1, 5, 9)))
        assertTrue(LyricsImport.isSameTiming(times(1, 5, 9), times(1, 5, 7, 12)))
        assertFalse(LyricsImport.isSameTiming(times(0, 5, 9), times(0, 6, 10)))
        assertFalse(LyricsImport.isSameTiming(times(1), LyricsText.parse("texto")))
    }
}
