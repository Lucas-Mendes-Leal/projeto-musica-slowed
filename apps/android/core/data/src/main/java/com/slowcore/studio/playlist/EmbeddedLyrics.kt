package com.slowcore.studio.playlist

import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Fase 18 (N5.4c): a letra que já vem dentro do arquivo da música (`extractEmbeddedLyricsFromArrayBuffer`): MP3 (USLT e
 * SYLT), M4A (©lyr), FLAC, Opus e Ogg (LYRICS). Lê só as partes do arquivo em que ela pode estar, sem carregar a música.
 */
object EmbeddedLyrics {
    /** Letras são pequenas; um tamanho maior que isso é de um arquivo estragado. */
    private const val MAX_TEXT_BYTES = 1_000_000

    /** O índice do M4A, que guarda também a capa. */
    private const val MAX_INDEX_BYTES = 32_000_000L
    private const val OGG_HEADER_BYTES = 64 * 1024

    fun read(file: FileChannel): LyricsContent? = runCatching {
        val head = file.bytes(0, 12)
        when {
            head.text(0, 3) == "ID3" -> id3(file, head)
            head.text(4, 4) == "ftyp" -> mp4(file)
            head.text(0, 4) == "fLaC" -> flac(file)
            head.text(0, 4) == "OggS" -> ogg(file.bytes(0, OGG_HEADER_BYTES))
            else -> null
        }
    }.getOrNull()

    // ---- MP3 ----

    private fun id3(file: FileChannel, head: ByteArray): LyricsContent? {
        val version = head.u8(3)
        if (version !in 3..4) return null
        fun size(bytes: ByteArray, at: Int) = if (version == 4) bytes.syncSafe(at) else bytes.u32(at)
        val end = minOf(file.size(), 10 + head.syncSafe(6))
        var pos = 10L
        if (head.u8(5) and 0x40 != 0) pos += size(file.bytes(pos, 4), 0).coerceAtLeast(4)
        var plain: String? = null
        var synced: String? = null
        while (pos + 10 <= end && (plain == null || synced == null)) {
            val frame = file.bytes(pos, 10)
            val id = frame.text(0, 4)
            val length = size(frame, 4)
            if (id == "\u0000\u0000\u0000\u0000" || length <= 0) break
            val start = pos + 10
            val stop = minOf(end, start + length)
            if (stop - start <= MAX_TEXT_BYTES) {
                if (id == "USLT" && length > 5 && plain == null) plain = unsynced(file.bytes(start, (stop - start).toInt()))
                if (id == "SYLT" && length > 7 && synced == null) synced = synced(file.bytes(start, (stop - start).toInt()))
            }
            pos = stop
        }
        if (synced == null && plain != null && LyricsText.parse(plain).synced) synced = plain
        return content(synced, plain)
    }

    private fun unsynced(data: ByteArray): String? {
        val encoding = data.u8(0)
        val start = data.afterZero(4, isWide(encoding))
        return id3Text(data.copyOfRange(start, data.size), encoding).ifEmpty { null }
    }

    private fun synced(data: ByteArray): String? {
        val encoding = data.u8(0)
        if (data.u8(4) != 2) return null // tempos em quadros do MP3, não em milissegundos
        val wide = isWide(encoding)
        var at = data.afterZero(6, wide)
        val lines = mutableListOf<String>()
        while (at < data.size) {
            val after = data.afterZero(at, wide)
            if (after + 4 > data.size) break
            val text = id3Text(data.copyOfRange(at, (after - if (wide) 2 else 1).coerceAtLeast(at)), encoding)
            if (text.isNotEmpty()) lines += YouTubeSubtitleParser.formatLrcTimestamp(data.u32(after)) + text
            at = after + 4
        }
        return lines.joinToString("\n").ifEmpty { null }
    }

    private fun isWide(encoding: Int) = encoding == 1 || encoding == 2

    private fun id3Text(bytes: ByteArray, encoding: Int): String {
        val text = when {
            !isWide(encoding) -> LyricsImport.utf8OrWindows(bytes)
            encoding == 2 || (bytes.size >= 2 && bytes.u8(0) == 0xFE && bytes.u8(1) == 0xFF) -> String(bytes, Charsets.UTF_16BE)
            else -> String(bytes, Charsets.UTF_16LE)
        }
        return clean(text)
    }

    /** Onde começa o que vem depois do próximo fim de texto. */
    private fun ByteArray.afterZero(start: Int, wide: Boolean): Int {
        val step = if (wide) 2 else 1
        var at = start
        while (at + step <= size) {
            if (this[at].toInt() == 0 && (!wide || this[at + 1].toInt() == 0)) return at + step
            at += step
        }
        return size
    }

    // ---- M4A ----

    private fun mp4(file: FileChannel): LyricsContent? {
        var pos = 0L
        while (pos + 8 <= file.size()) {
            val header = file.bytes(pos, 16)
            val size = when (val short = header.u32(0)) {
                0L -> file.size() - pos
                1L -> if (header.size == 16) ByteBuffer.wrap(header, 8, 8).long else return null
                else -> short
            }
            if (size < 8) return null
            if (header.text(4, 4) == "moov") {
                if (size > MAX_INDEX_BYTES) return null
                mp4Text(file.bytes(pos, size.toInt()))?.let { return it }
            }
            pos += size
        }
        return null
    }

    private fun mp4Text(index: ByteArray): LyricsContent? {
        for (i in 4..index.size - 24) {
            if (index.u8(i) != 0xA9 || index.text(i + 1, 3) != "lyr") continue
            val size = index.u32(i - 4)
            if (size < 24 || i - 4 + size > index.size) continue
            val end = i - 4 + size.toInt()
            var at = i + 4
            while (at + 16 <= end) {
                val child = index.u32(at)
                if (child < 16 || at + child > end) break
                if (index.text(at + 4, 4) == "data") {
                    LyricsImport.fromText(clean(String(index, at + 16, child.toInt() - 16, Charsets.UTF_8)))?.let { return it }
                }
                at += child.toInt()
            }
        }
        return null
    }

    // ---- FLAC, Opus e Ogg ----

    private fun flac(file: FileChannel): LyricsContent? {
        var pos = 4L
        while (pos + 4 <= file.size()) {
            val header = file.bytes(pos, 4)
            val length = header.u32(0).toInt() and 0xFFFFFF
            if (header.u8(0) and 0x7F == 4) comments(file.bytes(pos + 4, length), 0)?.let { return it }
            pos += 4 + length
            if (header.u8(0) and 0x80 != 0) break
        }
        return null
    }

    private fun ogg(head: ByteArray): LyricsContent? {
        for (i in 0..head.size - 16) {
            if (head.text(i, 8) == "OpusTags") return comments(head, i + 8)
            if (head.text(i, 7) == "\u0003vorbis") return comments(head, i + 7)
        }
        return null
    }

    private fun comments(bytes: ByteArray, start: Int): LyricsContent? {
        fun le(at: Long) = if (at + 4 <= bytes.size) Integer.reverseBytes(bytes.u32(at.toInt()).toInt()).toLong() and 0xFFFFFFFFL else Long.MAX_VALUE / 4
        var pos = start + 4 + le(start.toLong())
        val count = minOf(le(pos), 200)
        pos += 4
        var synced: String? = null
        var plain: String? = null
        for (i in 0 until count) {
            val length = le(pos)
            pos += 4
            if (length > 128_000 || pos + length > bytes.size) break
            val entry = String(bytes, pos.toInt(), length.toInt(), Charsets.UTF_8)
            pos += length
            val name = LyricsText.trim(entry.substringBefore('=', "")).uppercase()
            val value = LyricsText.trim(entry.substringAfter('=', ""))
            if (value.isEmpty()) continue
            when (name) {
                "LYRICS", "SYNCEDLYRICS" -> if (LyricsText.parse(value).synced) synced = value else if (plain == null) plain = value
                "UNSYNCEDLYRICS", "USLT" -> if (plain == null) plain = value
            }
        }
        return content(synced, plain)
    }

    // ---- leitura ----

    private fun content(synced: String?, plain: String?) = if (synced == null && plain == null) null else LyricsContent(synced, plain)

    private fun clean(text: String) = LyricsText.trim(text.trimEnd('\u0000'))

    /** Menos bytes do que o pedido quando o arquivo acaba antes. */
    private fun FileChannel.bytes(at: Long, length: Int): ByteArray {
        val buffer = ByteBuffer.allocate(minOf(length.toLong(), size() - at).coerceAtLeast(0).toInt())
        while (buffer.hasRemaining()) if (read(buffer, at + buffer.position()) < 0) break
        return buffer.array().copyOf(buffer.position())
    }

    private fun ByteArray.u8(at: Int) = this[at].toInt() and 0xFF

    private fun ByteArray.u32(at: Int): Long =
        (u8(at).toLong() shl 24) or (u8(at + 1).toLong() shl 16) or (u8(at + 2).toLong() shl 8) or u8(at + 3).toLong()

    private fun ByteArray.syncSafe(at: Int): Long =
        ((u8(at) and 0x7F).toLong() shl 21) or ((u8(at + 1) and 0x7F).toLong() shl 14) or ((u8(at + 2) and 0x7F).toLong() shl 7) or (u8(at + 3) and 0x7F).toLong()

    private fun ByteArray.text(at: Int, length: Int) = if (at + length <= size) String(this, at, length, Charsets.ISO_8859_1) else ""
}
