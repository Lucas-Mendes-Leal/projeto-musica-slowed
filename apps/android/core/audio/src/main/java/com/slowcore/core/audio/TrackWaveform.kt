package com.slowcore.core.audio

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/**
 * N5.1c: a onda da música, com a conta de `extractWaveformPeaks` (`apps/extension/src/audio/bpmEstimator.ts`): a
 * música dividida em 120 partes, o maior valor de cada uma olhando até uns 512 quadros dela, e tudo em relação à
 * parte mais alta, de 0 a 1 com três casas. Kotlin puro: roda nos testes do PC.
 */
object TrackWaveform {
    const val BARS = 120
    private const val SAMPLES_PER_BAR = 512

    /** Até este tamanho (1,3 s em 48 kHz) os quadros cabem todos na memória. */
    private const val HEAD_FRAMES = BARS * SAMPLES_PER_BAR
    private const val BLOCK_FRAMES = 64

    /**
     * Recebe a música aos pedaços, sem guardar ela inteira. Quais quadros olhar depende do tamanho total, por
     * isso [expectedFrames]; se a música acabar com outro tamanho (ou se ele não for conhecido, 0), a onda sai do
     * maior valor de cada 64 quadros, que na tela dá no mesmo.
     */
    class Collector(private val channels: Int, private val expectedFrames: Long) {
        private val head = FloatArray(HEAD_FRAMES)
        private var blocks = FloatArray(65_536)
        private val exact = FloatArray(BARS)
        private var frames = 0L
        private var bar = 0
        private var next = 0L
        private var end = 0L
        private var step = 1L

        init {
            require(channels >= 1) { "sem canais" }
            if (expectedFrames > 0) openBar(0)
        }

        private fun openBar(index: Int) {
            bar = index
            next = startOf(index, expectedFrames)
            end = endOf(index, expectedFrames)
            step = stepOf(next, end)
        }

        /** Amostras de 16 bits intercaladas, como o decodificador do Android entrega. */
        fun add(samples: ShortArray, count: Int) {
            for (f in 0 until count / channels) {
                var loudest = 0
                val base = f * channels
                for (c in 0 until channels) loudest = max(loudest, abs(samples[base + c].toInt()))
                push(loudest / 32768f)
            }
        }

        private fun push(value: Float) {
            if (frames < HEAD_FRAMES) head[frames.toInt()] = value
            val block = (frames / BLOCK_FRAMES).toInt()
            if (block == blocks.size) blocks = blocks.copyOf(blocks.size * 2)
            if (value > blocks[block]) blocks[block] = value
            if (frames == next && expectedFrames > HEAD_FRAMES && bar < BARS) {
                if (value > exact[bar]) exact[bar] = value
                next += step
                if (next >= end) if (bar + 1 < BARS) openBar(bar + 1) else bar = BARS
            }
            frames++
        }

        /** As 120 barras, em milésimos (0 a 1000). */
        fun result(): IntArray = when {
            frames == 0L -> IntArray(BARS)
            frames <= HEAD_FRAMES -> toThousandths(
                FloatArray(BARS) { b ->
                    val start = startOf(b, frames)
                    val end = endOf(b, frames)
                    var peak = 0f
                    for (i in start until end step stepOf(start, end)) if (i < frames) peak = max(peak, head[i.toInt()])
                    peak
                },
            )
            frames == expectedFrames -> toThousandths(exact)
            else -> toThousandths(
                FloatArray(BARS) { b ->
                    val first = (startOf(b, frames) / BLOCK_FRAMES).toInt()
                    val last = ((endOf(b, frames) - 1) / BLOCK_FRAMES).toInt()
                    (first..last).maxOf { blocks[it] }
                },
            )
        }
    }

    private fun startOf(bar: Int, frames: Long): Long = bar * frames / BARS

    private fun endOf(bar: Int, frames: Long): Long = max(startOf(bar, frames) + 1, (bar + 1) * frames / BARS)

    private fun stepOf(start: Long, end: Long): Long = max(1L, (end - start) / SAMPLES_PER_BAR)

    private fun toThousandths(peaks: FloatArray): IntArray {
        val loudest = peaks.max().toDouble()
        return if (loudest <= 0) IntArray(BARS) else IntArray(BARS) { floor(peaks[it] / loudest * 1000 + 0.5).toInt() }
    }

    /** Para guardar e mandar à tela: dois caracteres por barra. */
    fun encode(bars: IntArray): String = bars.joinToString("") { it.coerceIn(0, 1000).toString(36).padStart(2, '0') }

    /** null se o texto não for uma onda. */
    fun decode(text: String?): IntArray? {
        if (text == null || text.length != BARS * 2) return null
        return IntArray(BARS) { text.substring(it * 2, it * 2 + 2).toIntOrNull(36)?.takeIf { v -> v in 0..1000 } ?: return null }
    }
}
