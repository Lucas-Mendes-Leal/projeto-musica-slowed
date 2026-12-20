package com.slowcore.studio.playlist

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/** O texto de uma letra, com tempo, sem tempo ou os dois. */
data class LyricsContent(val syncedLyrics: String?, val plainLyrics: String?)

/** Fase 18 (N5.4c): a letra que vem de um arquivo ou que a pessoa colou (`LyricsPanel.tsx`). */
object LyricsImport {
    /** Uma letra de verdade tem poucos KB; acima disso foi um arquivo escolhido por engano. */
    const val MAX_FILE_BYTES = 1_000_000

    /** Cabe no arquivo guardado mesmo com o texto repetido com e sem tempo. */
    const val MAX_TEXT_CHARS = 50_000

    /** null = não é um arquivo de texto. Diferente do app antigo, entende também os do Bloco de Notas antigo. */
    fun decode(bytes: ByteArray): String? {
        fun starts(a: Int, b: Int) = bytes.size >= 2 && bytes[0] == a.toByte() && bytes[1] == b.toByte()
        val text = when {
            starts(0xFF, 0xFE) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            starts(0xFE, 0xFF) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            else -> utf8OrWindows(bytes)
        }
        return text.takeUnless { '\u0000' in it }
    }

    internal fun utf8OrWindows(bytes: ByteArray): String = try {
        val chars: CharBuffer = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes))
        chars.toString()
    } catch (_: CharacterCodingException) {
        String(bytes, Charset.forName("windows-1252"))
    }

    /** Uma legenda (.vtt, .srt) vira letra com tempo; o resto é lido como está. null = não tem texto. */
    fun fromFile(text: String): LyricsContent? = fromText(YouTubeSubtitleParser.vttOrSrtToLrc(text).ifEmpty { text })

    fun fromText(text: String): LyricsContent? {
        val clean = LyricsText.trim(text)
        if (clean.isEmpty()) return null
        val parsed = LyricsText.parse(clean)
        return if (parsed.synced) LyricsContent(clean, parsed.plainText.ifEmpty { clean }) else LyricsContent(null, clean)
    }

    /**
     * Corrigir uma palavra não perde o ajuste de tempo já feito; colar outra letra por cima, sim. É a mesma letra quando
     * pelo menos metade dos tempos já estava nela.
     */
    fun isSameTiming(before: LyricsText.Parsed, now: LyricsText.Parsed): Boolean {
        if (!before.synced || !now.synced) return false
        val times = before.lines.mapTo(HashSet()) { it.timeSeconds }
        return now.lines.count { it.timeSeconds in times } * 2 >= now.lines.size
    }
}
