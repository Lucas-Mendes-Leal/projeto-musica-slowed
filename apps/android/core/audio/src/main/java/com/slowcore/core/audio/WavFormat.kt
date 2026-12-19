package com.slowcore.core.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.pow

/** N4.10c: as contas do WAV exportado, as do app antigo (`wavEncoder.ts` e `renderedDuration.ts`). Kotlin puro. */
object WavFormat {
    const val TARGET_PEAK_DBTP = -1.0
    const val HEADER_BYTES = 44

    /** Estéreo, 16 bits. */
    const val FRAME_BYTES = 4

    /** `getReverbTailSeconds`: quanto o eco de cada sala soa depois da música. */
    fun tailSeconds(settings: EngineSettings): Double =
        if (!settings.effectsOn || settings.reverbWet <= 0) 0.0 else when (settings.reverbRoom) {
            "room" -> 1.1
            "hall" -> 2.4
            "cathedral" -> 3.8
            "dream" -> 3.2
            else -> 0.0
        }

    /** `calculateRenderedFrameCount`: o tamanho do arquivo para uma música de [inputFrames] quadros. */
    fun totalFrames(inputFrames: Long, sampleRate: Int, settings: EngineSettings): Long {
        // 1,15 em float vira 1,14999998: pelo texto volta o número do preset, o que o app antigo usa
        val speed = settings.speed.toString().toDouble() * 2.0.pow(settings.detuneCents.toString().toDouble() / 1200)
        val seconds = inputFrames.toDouble() / sampleRate / speed + tailSeconds(settings)
        return max(1L, ceil(seconds * sampleRate).toLong())
    }

    /** O ganho para o pico verdadeiro [peak] chegar a −1 dBTP; silêncio fica como está. */
    fun gainFor(peak: Float): Float = if (peak > 0f) (10.0.pow(TARGET_PEAK_DBTP / 20) / peak).toFloat() else 1f

    fun toPcm16(x: Float): Short {
        if (x.isNaN()) return 0
        val safe = x.coerceIn(-1f, 1f).toDouble()
        return Math.round(if (safe < 0) safe * 32768 else safe * 32767).toInt().toShort()
    }

    fun header(frames: Long, sampleRate: Int): ByteArray {
        val data = frames * FRAME_BYTES
        require(data + HEADER_BYTES - 8 <= 0xFFFFFFFFL) { "música comprida demais para um WAV" }
        return ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt((36 + data).toInt()).put("WAVE".toByteArray())
            .put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(sampleRate)
            .putInt(sampleRate * FRAME_BYTES).putShort(FRAME_BYTES.toShort()).putShort(16)
            .put("data".toByteArray()).putInt(data.toInt())
            .array()
    }

    /** `buildExportFilename`: "minha-musica-slowed-reverb+rain.wav". */
    fun fileName(title: String, speedId: String, ambiences: List<String>): String {
        val base = title.trim().replace(Regex("[<>:\"/\\\\|?*\\p{Cntrl}]+"), "-").replace(Regex("\\s+"), "-").take(MAX_TITLE)
        return base.ifEmpty { "musica" } + "-" + speedId + ambiences.joinToString("") { "+$it" } + ".wav"
    }

    /** O nome inteiro tem que caber nos 255 bytes do sistema de arquivos. */
    private const val MAX_TITLE = 80
}
