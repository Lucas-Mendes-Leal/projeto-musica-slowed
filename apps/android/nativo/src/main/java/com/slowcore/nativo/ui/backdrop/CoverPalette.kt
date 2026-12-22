package com.slowcore.nativo.ui.backdrop

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * N7.2a: as cores da capa para os fundos do Player, com a mesma conta do app antigo (`coverPalette.ts`).
 *
 * [base] é a cor que mais aparece, escurecida para o texto claro continuar legível; [accent], a mais viva com
 * presença razoável; [light], um tom claro dela para os brilhos. Todas em ARGB, sem transparência.
 */
data class CoverPalette(val base: Int, val accent: Int, val light: Int) {
    companion object {
        /** O roxo do tema: sem capa ou com ela estragada. */
        val DEFAULT = CoverPalette(base = 0xFF2E1065.toInt(), accent = 0xFF8B5CF6.toInt(), light = 0xFFC4B5FD.toInt())

        /** O lado da cópia da capa em que as cores são contadas. */
        const val SAMPLE_SIDE = 48

        private const val MIN_OPAQUE_PIXELS = 16
        private const val BASE_MAX_LIGHTNESS = 0.32
        private const val LIGHT_MIN_LIGHTNESS = 0.72

        /** Conta as cores em caixas de 4 bits por canal; null quando quase tudo é transparente. */
        fun of(pixels: IntArray): CoverPalette? {
            val bins = HashMap<Int, IntArray>() // quantidade, vermelho, verde, azul
            var opaque = 0
            for (pixel in pixels) {
                if (pixel ushr 24 < 128) continue
                val r = pixel shr 16 and 0xFF
                val g = pixel shr 8 and 0xFF
                val b = pixel and 0xFF
                val bin = bins.getOrPut((r shr 4 shl 8) or (g shr 4 shl 4) or (b shr 4)) { IntArray(4) }
                bin[0]++
                bin[1] += r
                bin[2] += g
                bin[3] += b
                opaque++
            }
            if (opaque < MIN_OPAQUE_PIXELS) return null
            val colors = bins.values.map { (count, r, g, b) ->
                Shade(count.toDouble() / opaque, Hsl.of(r.toDouble() / count, g.toDouble() / count, b.toDouble() / count))
            }

            // a cor dominante, puxando para as que têm alguma cor
            val dominant = colors.maxBy { it.share * (0.6 + it.hsl.s) }.hsl
            val base = Hsl(dominant.h, min(0.75, dominant.s), (dominant.l * 0.6).coerceIn(0.12, BASE_MAX_LIGHTNESS))

            // a mais viva entre as que ocupam pelo menos 1,5% da capa
            val vivid = colors.filter { it.share >= 0.015 }.ifEmpty { colors }
                .maxBy { sqrt(it.share) * it.hsl.s * it.hsl.s * (1 - abs(it.hsl.l - 0.55)) }.hsl
            val gray = vivid.s < 0.12
            val accent = if (gray) Hsl(0.0, 0.0, 0.62) else Hsl(vivid.h, max(0.45, vivid.s), vivid.l.coerceIn(0.48, 0.66))
            val light = if (gray) Hsl(0.0, 0.0, 0.88) else Hsl(accent.h, min(0.9, accent.s), max(LIGHT_MIN_LIGHTNESS, accent.l + 0.22))
            return CoverPalette(base.toArgb(), accent.toArgb(), light.toArgb())
        }
    }

    private class Shade(val share: Double, val hsl: Hsl)
}

/** Matiz (0 a 360), saturação e claridade (0 a 1). */
internal data class Hsl(val h: Double, val s: Double, val l: Double) {
    fun toArgb(): Int {
        val a = s * min(l, 1 - l)
        fun channel(n: Int): Int {
            val k = (n + h / 30) % 12
            return ((l - a * max(-1.0, minOf(k - 3, 9 - k, 1.0))).coerceIn(0.0, 1.0) * 255).roundToInt()
        }
        return (0xFF shl 24) or (channel(0) shl 16) or (channel(8) shl 8) or channel(4)
    }

    companion object {
        fun of(r: Double, g: Double, b: Double): Hsl {
            val rn = r / 255
            val gn = g / 255
            val bn = b / 255
            val top = maxOf(rn, gn, bn)
            val bottom = minOf(rn, gn, bn)
            val l = (top + bottom) / 2
            if (top == bottom) return Hsl(0.0, 0.0, l)
            val d = top - bottom
            val s = if (l > 0.5) d / (2 - top - bottom) else d / (top + bottom)
            val h = when (top) {
                rn -> (gn - bn) / d + if (gn < bn) 6 else 0
                gn -> (bn - rn) / d + 2
                else -> (rn - gn) / d + 4
            }
            return Hsl(h * 60, s, l)
        }
    }
}
