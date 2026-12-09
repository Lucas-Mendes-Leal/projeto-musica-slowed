package com.slowcore.studio.lab

import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.SystemClock
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Spike 5C.2 (só na versão de teste): lê a cópia do áudio e, se houver [track], toca de volta
 * sem efeito ("passagem limpa"). Nada é gravado em arquivo: cada bloco é medido e descartado
 * ou tocado na hora.
 *
 * A cada segundo registra o volume da cópia (dBFS), engasgos do AudioTrack e o atraso entre
 * o momento em que o bloco chegou na cópia e o momento em que sai pelo nosso AudioTrack.
 */
class PassthroughPump(
    private val record: AudioRecord,
    private val track: AudioTrack?,
    private val sampleRate: Int,
    private val channels: Int,
    private val log: (String) -> Unit,
) {
    data class Summary(
        val seconds: Double,
        val framesRead: Long,
        val avgRmsDb: Double,
        val silentPercent: Double,
        val underruns: Int,
        val medianLatencyMs: Double?,
        val avgDspLoadPercent: Double? = null,
    )

    @Volatile
    var stopRequested = false

    /** Processamento no lugar antes de tocar (tom, volume, limiter). Null = passagem limpa. */
    @Volatile
    var processor: ((ShortArray, Int) -> Unit)? = null

    /** false = toca silêncio no lugar da cópia (mantém o ritmo), para comparar com o original. */
    @Volatile
    var outputEnabled = true

    /** Roda até [seconds] (bloqueante). [onSecond] recebe o índice do segundo e o volume medido. */
    fun run(seconds: Double, onSecond: (Int, Double) -> Unit = { _, _ -> }): Summary {
        val buffer = ShortArray(sampleRate / 50 * channels) // blocos de 20 ms
        val window = RmsWindow()
        val total = RmsWindow()
        val latencies = mutableListOf<Double>()
        val recTs = AudioTimestamp()
        val trkTs = AudioTimestamp()
        var framesRead = 0L
        var silentFrames = 0L
        var second = 0
        var dspMsSum = 0.0
        var dspMsMax = 0.0
        var dspBlocks = 0
        var dspLoadSum = 0.0
        var dspLoadSeconds = 0
        var nextReportFrames = sampleRate.toLong()
        val startNs = SystemClock.elapsedRealtimeNanos()
        val endNs = startNs + (seconds * 1e9).toLong()
        record.startRecording()
        track?.play()
        log(
            "entrada buffer=${record.bufferSizeInFrames * 1000 / sampleRate} ms" +
                (track?.let { " saida modo=${performanceModeName(it.performanceMode)} buffer=${it.bufferSizeInFrames * 1000 / sampleRate} ms" } ?: ""),
        )
        try {
            while (!stopRequested && SystemClock.elapsedRealtimeNanos() < endNs) {
                val read = record.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                if (read <= 0) {
                    log("read=$read (erro ou fim)")
                    break
                }
                val frames = read / channels
                window.add(buffer, read)
                total.add(buffer, read)
                if (LabMath.isSilent(buffer, read)) silentFrames += frames
                processor?.let { process ->
                    val t0 = SystemClock.elapsedRealtimeNanos()
                    process(buffer, read)
                    val ms = (SystemClock.elapsedRealtimeNanos() - t0) / 1e6
                    dspMsSum += ms
                    dspBlocks += 1
                    if (ms > dspMsMax) dspMsMax = ms
                }
                if (!outputEnabled) buffer.fill(0, 0, read)
                track?.write(buffer, 0, read, AudioTrack.WRITE_BLOCKING)
                framesRead += frames
                if (framesRead >= nextReportFrames) {
                    nextReportFrames += sampleRate
                    val latency = if (track != null &&
                        record.getTimestamp(recTs, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS &&
                        track.getTimestamp(trkTs)
                    ) {
                        LabMath.latencyMs(
                            recFramePos = recTs.framePosition,
                            recNanos = recTs.nanoTime,
                            trackFramePos = trkTs.framePosition,
                            trackNanos = trkTs.nanoTime,
                            sampleRate = sampleRate,
                        ).also { latencies += it }
                    } else {
                        null
                    }
                    val rms = window.dbfs()
                    // carga do motor: tempo de processamento / duração do áudio do segundo
                    val load = if (dspBlocks > 0) dspMsSum / 1000.0 * 100.0 else null
                    log(
                        "s=$second copia=${"%.1f".format(rms)} dBFS" +
                            (latency?.let { " atraso=${"%.0f".format(it)} ms" } ?: "") +
                            (track?.let { " engasgos=${it.underrunCount}" } ?: "") +
                            (load?.let { " carga=${"%.1f".format(it)}% bloco_max=${"%.1f".format(dspMsMax)} ms" } ?: ""),
                    )
                    load?.let { dspLoadSum += it; dspLoadSeconds += 1 }
                    dspMsSum = 0.0
                    dspMsMax = 0.0
                    dspBlocks = 0
                    onSecond(second, rms)
                    window.reset()
                    second += 1
                }
            }
        } finally {
            runCatching { record.stop() }
            runCatching { track?.pause(); track?.flush() }
        }
        val elapsed = (SystemClock.elapsedRealtimeNanos() - startNs) / 1e9
        return Summary(
            seconds = elapsed,
            framesRead = framesRead,
            avgRmsDb = total.dbfs(),
            silentPercent = if (framesRead == 0L) 100.0 else silentFrames * 100.0 / framesRead,
            underruns = track?.underrunCount ?: 0,
            medianLatencyMs = LabMath.median(latencies),
            avgDspLoadPercent = if (dspLoadSeconds > 0) dspLoadSum / dspLoadSeconds else null,
        )
    }
}

private fun performanceModeName(mode: Int) = when (mode) {
    AudioTrack.PERFORMANCE_MODE_LOW_LATENCY -> "baixa-latencia"
    AudioTrack.PERFORMANCE_MODE_POWER_SAVING -> "economia"
    else -> "normal"
}

/** Volume médio (RMS) de um trecho, em dBFS. */
class RmsWindow {
    private var sumSquares = 0.0
    private var count = 0L

    fun add(samples: ShortArray, length: Int) {
        for (i in 0 until length) {
            val v = samples[i] / 32768.0
            sumSquares += v * v
        }
        count += length
    }

    fun dbfs(): Double = LabMath.toDbfs(if (count == 0L) 0.0 else sqrt(sumSquares / count))

    fun reset() {
        sumSquares = 0.0
        count = 0
    }
}

/** Contas puras do spike (testadas na JVM). */
object LabMath {
    const val SILENCE_DBFS = -120.0

    fun toDbfs(rms: Double): Double = if (rms <= 0.0) SILENCE_DBFS else max(SILENCE_DBFS, 20 * log10(rms))

    /** Bloco "mudo": nenhuma amostra passa de ±2 (ruído de arredondamento). */
    fun isSilent(samples: ShortArray, length: Int): Boolean {
        for (i in 0 until length) if (samples[i] > 2 || samples[i] < -2) return false
        return true
    }

    /**
     * Atraso entre a cópia e a saída para o mesmo quadro: o quadro N lido da cópia é o quadro N
     * escrito no AudioTrack (cópia 1:1). Cada carimbo diz quando um quadro passou por ali.
     */
    fun latencyMs(
        recFramePos: Long,
        recNanos: Long,
        trackFramePos: Long,
        trackNanos: Long,
        sampleRate: Int,
    ): Double {
        val frameDeltaNs = (recFramePos - trackFramePos) * 1e9 / sampleRate
        return (trackNanos - recNanos + frameDeltaNs) / 1e6
    }

    fun median(values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
    }
}
