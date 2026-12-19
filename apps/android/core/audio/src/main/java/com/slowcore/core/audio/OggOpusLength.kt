package com.slowcore.core.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * N4.8b: quantos quadros de som um arquivo Opus em Ogg tem de verdade (RFC 7845). O Opus grava pacotes
 * inteiros; a última página diz em que quadro o som acaba, e o que o decodificador entrega depois disso é
 * enchimento. O começo a descartar (pre-skip) está no cabeçalho e o Android já o corta.
 */
internal object OggOpusLength {
    /** O Opus conta os quadros sempre a 48 kHz. */
    const val SAMPLE_RATE = 48000

    private const val PAGE_HEADER = 27

    /** Os quadros do som, ou null se não for um Opus em Ogg completo. */
    fun frames(file: ByteArray): Long? {
        val buffer = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)
        var preSkip: Int? = null
        var last = -1L
        var at = 0
        while (at + PAGE_HEADER <= file.size && hasText(file, at, "OggS")) {
            val segments = file[at + 26].toInt() and 0xff
            val body = at + PAGE_HEADER + segments
            if (body > file.size) return null
            val size = (at + PAGE_HEADER until body).sumOf { file[it].toInt() and 0xff }
            if (body + size > file.size) return null
            if (preSkip == null) {
                if (size < 12 || !hasText(file, body, "OpusHead")) return null
                preSkip = buffer.getShort(body + 10).toInt() and 0xffff
            }
            // -1: nenhum pacote termina nesta página
            buffer.getLong(at + 6).let { if (it >= 0) last = it }
            at = body + size
        }
        if (at != file.size || preSkip == null) return null
        return (last - preSkip).takeIf { it > 0 }
    }

    private fun hasText(file: ByteArray, at: Int, text: String): Boolean =
        at + text.length <= file.size && text.indices.all { file[at + it] == text[it].code.toByte() }
}
