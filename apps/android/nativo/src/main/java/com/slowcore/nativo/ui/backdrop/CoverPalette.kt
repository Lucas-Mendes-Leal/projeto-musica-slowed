package com.slowcore.nativo.ui.backdrop

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * N7.2a: as cores da capa para os fundos do Player. Nasceu de `coverPalette.ts`; na N7.2c, com capas de verdade, a
 * conta passou a juntar os tons parecidos: um vermelho espalhado em dez tons perdia para um bege só.
 *
 * [base] é a cor que mais aparece, escurecida para o texto claro continuar legível; [accent], a mais viva com presença
 * razoável; [light], um tom claro dela para os brilhos; [second], outra cor forte da capa ou, sem ela, um tom fundo da
 * [accent]. Todas em ARGB, sem transparência.
 */
data class CoverPalette(val base: Int, val accent: Int, val light: Int, val second: Int) {
    companion object {
        /** O roxo do tema: sem capa ou com ela estragada. */
        val DEFAULT = CoverPalette(base = 0xFF2E1065.toInt(), accent = 0xFF8B5CF6.toInt(), light = 0xFFC4B5FD.toInt(), second = 0xFF0891B2.toInt())

        /** O lado da cópia da capa em que as cores são contadas. */
        const val SAMPLE_SIDE = 48

        private const val MIN_OPAQUE_PIXELS = 16
        private const val BASE_MAX_LIGHTNESS = 0.32
        private const val LIGHT_MIN_LIGHTNESS = 0.72

        /** Os matizes são contados em 24 grupos de 15 graus. */
        private const val HUES = 24

        /** Menos força que isto é capa em preto e branco. */
        private const val MIN_FORCE = 0.008

        /** A segunda cor fica a pelo menos 45 graus da primeira e tem parte da força dela. */
        private const val SECOND_AWAY = 3
        private const val SECOND_FORCE = 0.12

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
                Shade(count.toDouble() / opaque, r.toDouble() / count, g.toDouble() / count, b.toDouble() / count)
            }

            // a cor dominante, puxando para as que têm alguma cor
            val dominant = colors.maxBy { it.share * (0.6 + it.chroma) }
                // num quase preto, a cor é só sujeira da imagem
                .let { it.hsl.copy(s = it.hsl.s * min(1.0, it.chroma / 0.1)) }
            val base = Hsl(dominant.h, min(0.75, dominant.s), (dominant.l * 0.6).coerceIn(0.12, BASE_MAX_LIGHTNESS))

            val force = DoubleArray(HUES)
            for (it in colors) force[it.hue] += it.force
            // com os vizinhos, para uma cor na divisa de dois grupos não perder metade da força
            val wide = DoubleArray(HUES) { force[it] + 0.5 * (force[(it + 1) % HUES] + force[(it + HUES - 1) % HUES]) }
            fun away(a: Int, b: Int) = abs(a - b).let { min(it, HUES - it) }
            fun mean(hue: Int): Hsl {
                val near = colors.filter { away(it.hue, hue) <= 1 && it.force > 0 }
                val total = near.sumOf { it.force }
                return Hsl.of(near.sumOf { it.r * it.force } / total, near.sumOf { it.g * it.force } / total, near.sumOf { it.b * it.force } / total)
            }

            val first = wide.indices.maxBy { wide[it] }
            if (wide[first] < MIN_FORCE) return CoverPalette(base.toArgb(), Hsl(0.0, 0.0, 0.62).toArgb(), Hsl(0.0, 0.0, 0.88).toArgb(), Hsl(0.0, 0.0, 0.42).toArgb())
            val accent = mean(first).let { Hsl(it.h, max(0.5, it.s), it.l.coerceIn(0.48, 0.66)) }
            val light = Hsl(accent.h, min(0.9, accent.s), max(LIGHT_MIN_LIGHTNESS, accent.l + 0.22))
            val other = wide.indices.filter { away(it, first) >= SECOND_AWAY }.maxBy { wide[it] }
            val second = if (wide[other] < max(MIN_FORCE, wide[first] * SECOND_FORCE)) {
                accent.copy(l = 0.4)
            } else {
                mean(other).let { Hsl(it.h, max(0.45, it.s), it.l.coerceIn(0.42, 0.62)) }
            }
            return CoverPalette(base.toArgb(), accent.toArgb(), light.toArgb(), second.toArgb())
        }
    }

    private class Shade(val share: Double, val r: Double, val g: Double, val b: Double) {
        val hsl = Hsl.of(r, g, b)

        /** O quanto a cor se afasta do cinza; ao contrário da saturação, não engana nos tons quase pretos. */
        val chroma = (maxOf(r, g, b) - minOf(r, g, b)) / 255
        val force = share * chroma * sqrt(chroma)
        val hue = (hsl.h / (360 / HUES)).toInt() % HUES
    }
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
