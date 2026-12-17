package com.slowcore.studio.studio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Process
import android.util.Log
import androidx.annotation.RequiresApi
import com.slowcore.studio.dsp.StudioDsp
import kotlin.concurrent.thread

/**
 * Camada B ao vivo (Etapa 5C.4.1): copia o som dos apps de mídia (API padrão de captura, com
 * o consentimento do usuário), silencia o original na sessão dele, muda o tom no motor nativo
 * (com limiter) e toca pelo AudioTrack do SlowCore. Nada é gravado em arquivo nem enviado.
 *
 * Camada C (Etapa 5C.4.3): no Slowed de verdade a saída toca mais devagar que a cópia chega;
 * a diferença fica numa fila em memória ([PcmFifo]) e a [BufferPump] pausa/retoma o app.
 */
class StudioEngine(
    private val projection: MediaProjection,
    private val targetSessionId: Int,
    initialSemitones: Float,
    initialVinylSpeed: Float?,
    private val source: SourceControl?,
    /** 5C.4.4: blocos menores no tom (menos atraso, qualidade um pouco menor), para vídeo. */
    private val lowLatency: Boolean,
    /** Filtro anti-chiado do catálogo (Nightcore: 16 kHz), ligado quando o tom sobe. */
    private val antiHissHz: Float,
    private val listener: Listener,
) {
    /** Pausa/retoma o app de música (MediaController). null = sem o acesso "ver a música". */
    interface SourceControl {
        fun pause()

        fun play()
    }

    enum class StopReason { USER, COPY_BLOCKED, CAPTURE_ENDED, ERROR }

    interface Listener {
        /** Chamado na thread de áudio quando o som do SlowCore começa (sessão da nossa saída). */
        fun onStarted(outputSessionId: Int)

        /** Chamado uma única vez, na thread de áudio. */
        fun onStopped(reason: StopReason)
    }

    private val lock = Any()
    private var muter: SessionMuter? = null
    private var worker: Thread? = null

    @Volatile
    private var running = false

    @Volatile
    private var stopReason = StopReason.USER

    @Volatile
    var semitones: Float = initialSemitones
        private set

    @Volatile
    private var dsp: StudioDsp? = null

    /** Velocidade do Slowed de verdade (null = ao vivo, só tom). */
    @Volatile
    var vinylSpeed: Float? = initialVinylSpeed?.takeIf { source != null }?.let { VinylPlan.clampSpeed(it) }
        private set

    private val fifo = PcmFifo(SAMPLE_RATE * CHANNELS * FIFO_SECONDS)
    private val pump = BufferPump()

    /** Números para a Bolha e para o `dumpsys` (5C.4.4). */
    data class Stats(
        /** Da cópia até o alto-falante; null no Slowed de verdade (lá o atraso é de propósito). */
        val latencyMs: Int?,
        val outputBufferMs: Int,
        val stretchMs: Int,
        val queueMs: Int,
        val underruns: Int,
    )

    @Volatile
    var stats: Stats? = null
        private set

    /** Quadros copiados que nunca vão tocar (silêncio do app pausado pela bomba). */
    @Volatile
    private var skippedFrames = 0L

    /** Chamar só com a permissão de áudio concedida. */
    @RequiresApi(Build.VERSION_CODES.Q)
    fun start() {
        check(worker == null) { "Modo Estúdio já iniciado" }
        running = true
        worker = thread(name = "slowcore-studio", priority = Thread.MAX_PRIORITY) { runLoop() }
    }

    fun setPitch(value: Float) {
        semitones = value
        dsp?.let { applyPitch(it, value) }
    }

    private fun applyPitch(engine: StudioDsp, value: Float) {
        engine.setPitchSemitones(value)
        engine.setLowPassHz(StudioModePlanner.lowPassForPitch(value, antiHissHz))
    }

    /** O app de música trocou de sessão (outra faixa/app): silencia a nova e devolve a antiga. */
    fun retarget(sessionId: Int) {
        if (sessionId <= 0 || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        synchronized(lock) {
            if (!running || muter == null) return
            val next = SessionMuter(sessionId)
            runCatching { next.mute() }.onFailure { Log.w(TAG, "mute da sessão $sessionId falhou", it) }
            muter?.release()
            muter = next
        }
    }

    /**
     * Liga (velocidade) ou desliga (null) o Slowed de verdade. Desligar volta a tocar ao vivo.
     * Sem controle do app não liga (a fila só cresceria): retorna false.
     */
    fun setVinyl(speed: Float?): Boolean {
        val next = speed?.let { VinylPlan.clampSpeed(it) }
        if (next != null && source == null) return false
        if (next == vinylSpeed) return true
        vinylSpeed = next
        if (next == null) {
            fifo.clear()
            resumeIfPausedByUs()
        }
        return true
    }

    /** O usuário pausou no app: para de tocar o que sobrou na fila (resposta imediata). */
    fun onUserPaused() {
        pump.forget()
        if (vinylSpeed != null) fifo.clear()
    }

    /** O usuário deu play no app enquanto a bomba segurava: ela deixa de segurar. */
    fun onUserPlayed() = pump.forget()

    /** Faixa nova. Pulada pelo usuário: descarta a fila; fim natural: deixa o final tocar. */
    fun onTrackChanged(naturalEnd: Boolean) {
        if (vinylSpeed != null && !naturalEnd) fifo.clear()
    }

    private fun resumeIfPausedByUs() {
        if (!pump.pausedByUs) return
        pump.forget()
        runCatching { source?.play() }.onFailure { Log.w(TAG, "não deu para retomar o app", it) }
    }

    fun stop(reason: StopReason = StopReason.USER) {
        stopReason = reason
        running = false
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun runLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        var record: AudioRecord? = null
        var track: AudioTrack? = null
        var engine: StudioDsp? = null
        var writer: Thread? = null
        try {
            // Partes demoradas antes do som: efeito de mute pronto, motor e saída criados
            synchronized(lock) { muter = SessionMuter(targetSessionId).also { it.prepare() } }
            val quality = if (lowLatency) StudioDsp.Quality.LOW_LATENCY else StudioDsp.Quality.CHEAPER
            engine = StudioDsp(SAMPLE_RATE, CHANNELS, BLOCK_FRAMES * 4, quality)
                .also { applyPitch(it, semitones) }
            dsp = engine
            record = buildRecord()
            track = buildTrack()
            // 5C.4.4: saída começa pequena e cresce só se faltar som
            val capacity = track.bufferCapacityInFrames
            tuner = OutputBufferTuner(OUTPUT_START_FRAMES, OUTPUT_STEP_FRAMES, capacity)
                .also { track.setBufferSizeInFrames(it.sizeFrames) }
            val buffer = ShortArray(BLOCK_FRAMES * CHANNELS)
            val watchdog = SilenceWatchdog(SAMPLE_RATE)
            var blocks = 0

            record.startRecording()
            // a saída só começa a tocar cheia (writeLoop), e o original é silenciado nessa hora
            val output = track
            writer = thread(name = "slowcore-studio-out", priority = Thread.MAX_PRIORITY) { writeLoop(output) }

            while (running) {
                val read = record.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                if (read <= 0) {
                    stop(StopReason.CAPTURE_ENDED)
                    break
                }
                val silent = SilenceWatchdog.isSilent(buffer, read)
                if (watchdog.onBlock(read / CHANNELS, silent)) {
                    stop(StopReason.COPY_BLOCKED)
                    break
                }
                val vinyl = vinylSpeed
                // App pausado pela bomba: o silêncio que chega não é música, não entra na fila
                if (vinyl != null && pump.pausedByUs && silent) {
                    skippedFrames += read / CHANNELS
                    pumpStep()
                    continue
                }
                engine.process(buffer, read)
                if (vinyl == null) fifo.trimTo(LIVE_MAX_SAMPLES - read) // ao vivo: fila bem curta
                fifo.write(buffer, read)
                if (vinyl != null) pumpStep()
                if (++blocks % STATS_EVERY_BLOCKS == 0) measure(record, output, engine)
            }
        } catch (error: RuntimeException) {
            Log.w(TAG, "Modo Estúdio falhou", error)
            stopReason = StopReason.ERROR
        } finally {
            running = false
            runCatching { writer?.join(WRITER_JOIN_MS) }
            resumeIfPausedByUs()
            // Devolve o som original primeiro, depois cala o nosso (sem silêncio no meio)
            synchronized(lock) {
                muter?.release()
                muter = null
            }
            runCatching { record?.stop() }
            record?.release()
            runCatching { track?.pause(); track?.flush() }
            track?.release()
            dsp = null
            engine?.close()
            running = false
            listener.onStopped(stopReason)
        }
    }

    private val recTs = AudioTimestamp()
    private val trackTs = AudioTimestamp()

    private var tuner: OutputBufferTuner? = null

    private fun measure(record: AudioRecord, track: AudioTrack, engine: StudioDsp) {
        tuner?.onUnderruns(track.underrunCount)?.let { track.setBufferSizeInFrames(it) }
        val stretchFrames = engine.latencyFrames
        val latency = if (vinylSpeed == null &&
            record.getTimestamp(recTs, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS &&
            track.getTimestamp(trackTs)
        ) {
            // quadro tocado → quadro copiado: soma o que foi descartado e tira o atraso do tom
            val dropped = fifo.droppedSamples / CHANNELS + skippedFrames
            VinylPlan.latencyMs(
                recTs.framePosition,
                recTs.nanoTime,
                trackTs.framePosition + dropped - stretchFrames,
                trackTs.nanoTime,
                SAMPLE_RATE,
            ).toInt().takeIf { it in 0..5_000 }
        } else {
            null
        }
        stats = Stats(
            latencyMs = latency,
            outputBufferMs = track.bufferSizeInFrames * 1000 / SAMPLE_RATE,
            stretchMs = stretchFrames * 1000 / SAMPLE_RATE,
            queueMs = VinylPlan.samplesToMs(fifo.buffered, SAMPLE_RATE, CHANNELS).toInt(),
            underruns = track.underrunCount,
        )
    }

    private fun pumpStep() {
        val bufferedMs = VinylPlan.samplesToMs(fifo.buffered, SAMPLE_RATE, CHANNELS)
        when (pump.decide(bufferedMs)) {
            BufferPump.Action.PAUSE_SOURCE -> runCatching { source?.pause() }
            BufferPump.Action.PLAY_SOURCE -> runCatching { source?.play() }
            BufferPump.Action.NONE -> Unit
        }
    }

    /** Thread de saída: toca a fila no ritmo do disco (taxa menor = mais lento e mais grave). */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun writeLoop(track: AudioTrack) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val out = ShortArray(BLOCK_FRAMES * CHANNELS)
        var appliedRate = SAMPLE_RATE
        var playing = false
        var queuedFrames = 0
        try {
            while (running) {
                val rate = VinylPlan.playbackRateHz(SAMPLE_RATE, vinylSpeed)
                if (rate != appliedRate && track.setPlaybackRate(rate) == AudioTrack.SUCCESS) appliedRate = rate
                val n = fifo.read(out, out.size, READ_TIMEOUT_MS)
                if (n <= 0) continue
                if (playing) {
                    track.write(out, 0, n, AudioTrack.WRITE_BLOCKING)
                    continue
                }
                // 5C.4.4: enche a saída antes do play (sem falta de som/chiado no começo)
                val written = track.write(out, 0, n, AudioTrack.WRITE_NON_BLOCKING).coerceAtLeast(0)
                queuedFrames += written / CHANNELS
                if (written < n || queuedFrames >= track.bufferSizeInFrames) {
                    track.play()
                    playing = true
                    synchronized(lock) { muter?.mute() } // nosso som e o silêncio do original juntos
                    listener.onStarted(track.audioSessionId)
                    if (written < n) track.write(out, written, n - written, AudioTrack.WRITE_BLOCKING)
                }
            }
        } catch (error: RuntimeException) {
            Log.w(TAG, "saída do Modo Estúdio falhou", error)
            stop(StopReason.ERROR)
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    @SuppressLint("MissingPermission") // conferida pelo serviço antes de start()
    private fun buildRecord(): AudioRecord {
        val minBytes = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        return AudioRecord.Builder()
            .setAudioFormat(format(AudioFormat.CHANNEL_IN_STEREO))
            .setBufferSizeInBytes(minBytes * 2)
            .setAudioPlaybackCaptureConfig(
                AudioPlaybackCaptureConfiguration.Builder(projection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .excludeUid(Process.myUid()) // nunca copiar o próprio SlowCore
                    .build(),
            )
            .build()
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun buildTrack(): AudioTrack = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .setAllowedCapturePolicy(AudioAttributes.ALLOW_CAPTURE_BY_NONE)
                .build(),
        )
        .setAudioFormat(format(AudioFormat.CHANNEL_OUT_STEREO))
        .setBufferSizeInBytes(
            AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT) * 2,
        )
        // Sem PERFORMANCE_MODE_LOW_LATENCY: a saída rápida pula o realce de som global que o
        // aparelho aplica à música (moto g05: efeito na sessão 0 só na saída "deep buffer"),
        // e a cópia soava mais baixa e seca que o original. Mesma saída = mesmo som.
        .setTransferMode(AudioTrack.MODE_STREAM)
        .build()

    private fun format(channelMask: Int) = AudioFormat.Builder()
        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
        .setSampleRate(SAMPLE_RATE)
        .setChannelMask(channelMask)
        .build()

    private companion object {
        const val TAG = "SlowCoreStudio"
        const val SAMPLE_RATE = 48_000
        const val CHANNELS = 2
        const val BLOCK_FRAMES = SAMPLE_RATE / 100 // 10 ms (5C.4.4: era 20 ms)
        const val FIFO_SECONDS = 10 // a bomba segura até 6 s; o resto é folga
        const val LIVE_MAX_SAMPLES = SAMPLE_RATE * CHANNELS * 6 / 100 // 60 ms (era 0,2 s)
        const val OUTPUT_START_FRAMES = SAMPLE_RATE * 40 / 1000 // 40 ms
        const val OUTPUT_STEP_FRAMES = SAMPLE_RATE * 10 / 1000 // +10 ms a cada falta de som
        const val READ_TIMEOUT_MS = 100L
        const val WRITER_JOIN_MS = 500L
        const val STATS_EVERY_BLOCKS = 25 // ~0,25 s
    }
}
