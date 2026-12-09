package com.slowcore.studio.studio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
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
 */
class StudioEngine(
    private val projection: MediaProjection,
    private val targetSessionId: Int,
    initialSemitones: Float,
    private val listener: Listener,
) {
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

    /** Chamar só com a permissão de áudio concedida. */
    @RequiresApi(Build.VERSION_CODES.Q)
    fun start() {
        check(worker == null) { "Modo Estúdio já iniciado" }
        running = true
        worker = thread(name = "slowcore-studio", priority = Thread.MAX_PRIORITY) { runLoop() }
    }

    fun setPitch(value: Float) {
        semitones = value
        dsp?.setPitchSemitones(value)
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
        try {
            // Partes demoradas antes do som: efeito de mute pronto, motor e saída criados
            synchronized(lock) { muter = SessionMuter(targetSessionId).also { it.prepare() } }
            engine = StudioDsp(SAMPLE_RATE, CHANNELS, BLOCK_FRAMES * 4).also { it.setPitchSemitones(semitones) }
            dsp = engine
            record = buildRecord()
            track = buildTrack()
            val buffer = ShortArray(BLOCK_FRAMES * CHANNELS)
            val watchdog = SilenceWatchdog(SAMPLE_RATE)

            record.startRecording()
            track.play()
            synchronized(lock) { muter?.mute() }
            listener.onStarted(track.audioSessionId)

            while (running) {
                val read = record.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                if (read <= 0) {
                    stop(StopReason.CAPTURE_ENDED)
                    break
                }
                if (watchdog.onBlock(read / CHANNELS, SilenceWatchdog.isSilent(buffer, read))) {
                    stop(StopReason.COPY_BLOCKED)
                    break
                }
                engine.process(buffer, read)
                track.write(buffer, 0, read, AudioTrack.WRITE_BLOCKING)
            }
        } catch (error: RuntimeException) {
            Log.w(TAG, "Modo Estúdio falhou", error)
            stopReason = StopReason.ERROR
        } finally {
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
        const val BLOCK_FRAMES = SAMPLE_RATE / 50 // 20 ms
    }
}
