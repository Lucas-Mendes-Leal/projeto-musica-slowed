package com.slowcore.core.audio

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * O único processador da cadeia do Media3 (ADR 014): entrega cada bloco ao motor C++ numa chamada
 * só. Aceita PCM 16 bits mono ou estéreo e devolve sempre estéreo 16 bits na mesma taxa.
 * Outros formatos passam direto (processador inativo), sem efeito.
 *
 * N4.2b: a velocidade e o tom são deste processador, não do Media3. Trocar no meio vale a partir do
 * próximo bloco, sem esvaziar nada (as caudas continuam), e o [SpeedMap] diz ao Media3 quanto da
 * música já tocou, para a posição ficar certa mesmo com o som de antes ainda saindo.
 *
 * N4.3b/N4.4: os filtros e a saturação do preset ([EngineSettings]); trocar ao vivo desliza no motor,
 * sem estalo.
 *
 * N4.6c: com [rain], os loops de chuva e tempestade entram quando o ajuste pede e o loop fica pronto
 * (preparado fora do áudio por [RainTextures]); sem ele, o motor toca sem chuva.
 *
 * N4.7b: o "mesmo volume" é um ganho na entrada, por faixa ([trackGain]), como o `inputGain` de cada
 * faixa no tocador do app antigo. O Media3 avisa este processador (flush com a faixa) logo depois do
 * último quadro da faixa anterior, então o ganho troca no quadro exato. Ligar/desligar no meio desliza
 * em 30 ms (como o app antigo); a medida que chega com a música tocando desliza devagar ([LATE_GLIDE_SECONDS]).
 */
@UnstableApi
class EngineProcessor(private val rain: RainTextures? = null) : BaseAudioProcessor() {
    private var handle = 0L
    private var configured: AudioProcessor.AudioFormat? = null
    private var input: ByteBuffer = ByteBuffer.allocateDirect(0)
    private var output: ByteBuffer = ByteBuffer.allocateDirect(0)
    @Volatile private var requested = EngineSettings()
    private var applied = requested
    private val map = SpeedMap()
    private var outFrames = 0L
    private val rainAttached = BooleanArray(2)
    private var currentItem: MediaItem? = null
    @Volatile private var gainVersion = 0
    @Volatile private var gainGlideSeconds = TOGGLE_GLIDE_SECONDS
    private var appliedGainVersion = 0
    private val period = Timeline.Period()
    private val window = Timeline.Window()

    /**
     * N4.7b: o ganho de entrada de cada faixa (1 = como está). Chamado na linha do áudio, a cada faixa
     * que começa e depois de [refreshTrackGain]; tem que ser rápido e não travar.
     */
    @Volatile var trackGain: ((MediaItem) -> Float)? = null

    /** A faixa que está entrando no motor agora (a do último flush). */
    val currentMediaItem: MediaItem? get() = currentItem

    /** Pede para recalcular o ganho da faixa atual (vale a partir do próximo bloco, deslizando com essa constante). */
    fun refreshTrackGain(glideSeconds: Double = TOGGLE_GLIDE_SECONDS) {
        gainGlideSeconds = glideSeconds
        gainVersion++
    }

    /** Blocos processados desde que o fluxo abriu (para diagnóstico e testes). */
    @Volatile var processedBlocks: Long = 0L
        private set

    /** Ritmo pedido (velocidade × tom), o que a música anda por segundo de som. */
    val rate: Double get() = requested.rate

    /** Ajustes pedidos agora (os que valem a partir do próximo bloco). */
    val settings: EngineSettings get() = requested

    /** Pode ser chamado de qualquer linha de execução; vale a partir do próximo bloco. */
    fun setSettings(settings: EngineSettings) {
        requested = settings
    }

    /** Volume da música medido para a chuva (LUFS aproximado), NaN antes da primeira medida (diagnóstico). */
    val musicLoudness: Double get() = if (handle != 0L) NativeEngine.musicLoudness(handle) else Double.NaN

    /** Ganho atual da chuva (0) ou da tempestade (1), para diagnóstico. */
    fun rainGain(kind: Int): Double = if (handle != 0L) NativeEngine.rainGain(handle, kind) else 0.0

    /** Só a velocidade e o tom, mantendo os efeitos. */
    fun setSpeed(speed: Float, detuneCents: Float) {
        requested = requested.copy(speed = speed, detuneCents = detuneCents)
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (!EngineFormats.isSupported(inputAudioFormat.encoding, inputAudioFormat.channelCount)) {
            return AudioProcessor.AudioFormat.NOT_SET // não suportado: o Media3 passa o áudio direto
        }
        return AudioProcessor.AudioFormat(inputAudioFormat.sampleRate, 2, C.ENCODING_PCM_16BIT)
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        currentItem = itemOf(streamMetadata)
        val format = inputAudioFormat
        if (format != configured || handle == 0L) {
            releaseEngine()
            handle = NativeEngine.create(format.sampleRate.toFloat(), format.channelCount, MAX_BLOCK_FRAMES)
            configured = format
            processedBlocks = 0
            rainAttached.fill(false)
            Log.i(TAG, "motor ligado: ${format.sampleRate} Hz, ${format.channelCount} canal(is) → estéreo 16 bits")
        }
        applied = requested
        NativeEngine.setSpeed(handle, applied.speed, applied.detuneCents)
        sendEffects(applied)
        attachRain()
        NativeEngine.reset(handle) // começo ou pulo: zera caudas e a leitura, e entra direto nos ajustes
        appliedGainVersion = gainVersion
        NativeEngine.setInputGain(handle, gainForCurrent(), true, TOGGLE_GLIDE_SECONDS) // a faixa começa já no volume dela
        map.reset(applied.rate)
        outFrames = 0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        applyRequestedSpeed()
        attachRain()
        if (appliedGainVersion != gainVersion) {
            appliedGainVersion = gainVersion
            NativeEngine.setInputGain(handle, gainForCurrent(), false, gainGlideSeconds)
        }
        if (input.capacity() < bytes) input = ByteBuffer.allocateDirect(bytes * 2).order(ByteOrder.nativeOrder())
        input.clear()
        input.put(inputBuffer)
        input.flip()
        val written = NativeEngine.process(handle, input, bytes, ensureOutput(NativeEngine.maxOutputBytes(handle, bytes)), output.capacity())
        emit(written)
        processedBlocks++
    }

    override fun onQueueEndOfStream() {
        if (handle == 0L) return
        val written = NativeEngine.finish(handle, ensureOutput(FINISH_BYTES), output.capacity())
        if (written > 0) emit(written)
    }

    /** Quanto da música (em µs) corresponde a `playoutUs` de som já saído desde o último flush. */
    fun mediaDurationUs(playoutUs: Long): Long {
        if (!isActive) return playoutUs
        val rate = inputAudioFormat.sampleRate.toLong()
        val frames = playoutUs * rate / 1_000_000L
        return (map.inputFramesAt(frames) * 1_000_000.0 / rate).toLong()
    }

    override fun onReset() {
        releaseEngine()
        configured = null
    }

    private fun applyRequestedSpeed() {
        val wanted = requested
        if (wanted === applied) return
        if (wanted.rate != applied.rate) {
            map.change(outFrames, NativeEngine.readPosition(handle), wanted.rate)
            NativeEngine.setSpeed(handle, wanted.speed, wanted.detuneCents)
        }
        if (!wanted.sameEffects(applied)) sendEffects(wanted)
        applied = wanted
    }

    private fun gainForCurrent(): Float {
        val item = currentItem ?: return 1f
        return trackGain?.invoke(item)?.takeIf { it.isFinite() && it >= 0f } ?: 1f
    }

    /** A faixa do fluxo que começa, pelo período que o Media3 informa no flush. */
    private fun itemOf(meta: AudioProcessor.StreamMetadata): MediaItem? {
        val timeline = meta.timeline
        val uid = meta.periodUid ?: return null
        if (timeline.isEmpty) return null
        val index = timeline.getIndexOfPeriod(uid)
        if (index == C.INDEX_UNSET) return null
        timeline.getPeriod(index, period)
        return timeline.getWindow(period.windowIndex, window).mediaItem
    }

    /** Liga ao motor o loop de chuva que o ajuste pede, assim que ele fica pronto. */
    private fun attachRain() {
        val source = rain ?: return
        val s = applied
        for (kind in RainTextures.Kind.entries) {
            if (rainAttached[kind.code]) continue
            val level = if (kind == RainTextures.Kind.RAIN) s.rainLevel else s.stormLevel
            if (!s.effectsOn || level <= 0.0) continue
            val texture = source.textureFor(kind, inputAudioFormat.sampleRate)
            if (texture != 0L) {
                NativeEngine.setRainTexture(handle, kind.code, texture)
                rainAttached[kind.code] = true
                Log.i(TAG, "${kind.name.lowercase()} ligada no motor (nível $level, ${inputAudioFormat.sampleRate} Hz)")
            }
        }
    }

    private fun sendEffects(s: EngineSettings) {
        NativeEngine.setEffects(
            handle, s.effectsOn, s.highPassHz, s.lowPassHz, s.bassBoostDb, s.midGainDb, s.trebleGainDb, s.saturation,
            s.reverbRoomCode, s.reverbWet, s.pan8d, s.pan8dRateHz, s.wowFlutter, s.tapeHiss,
            s.rainLevel, s.stormLevel,
        )
    }

    private fun ensureOutput(bytes: Int): ByteBuffer {
        if (output.capacity() < bytes) output = ByteBuffer.allocateDirect(bytes * 2).order(ByteOrder.nativeOrder())
        return output
    }

    private fun emit(written: Int) {
        val out = replaceOutputBuffer(written)
        output.position(0)
        output.limit(written)
        out.put(output)
        out.flip()
        output.clear()
        outFrames += written / 4
    }

    private fun releaseEngine() {
        if (handle != 0L) NativeEngine.release(handle)
        handle = 0L
    }

    companion object {
        /** Ligar/desligar o "mesmo volume": o `setTargetAtTime(…, 0.03)` do app antigo. */
        const val TOGGLE_GLIDE_SECONDS = 0.03

        /**
         * A medida da música que já está tocando (nunca tinha sido medida): o volume vai devagar (95 % em
         * 3 s), para não soar como um tranco. O app antigo media a música antes de tocar.
         */
        const val LATE_GLIDE_SECONDS = 1.0

        private const val MAX_BLOCK_FRAMES = 8192
        private const val FINISH_BYTES = 64 * 4
        private const val TAG = "SlowCoreEngine"
    }
}

/** Regras de formato do motor, testáveis sem o Android. */
object EngineFormats {
    fun isSupported(encoding: Int, channelCount: Int): Boolean =
        encoding == C.ENCODING_PCM_16BIT && channelCount in 1..2
}
