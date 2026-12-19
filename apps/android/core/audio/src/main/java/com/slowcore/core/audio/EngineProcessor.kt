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
import kotlin.math.abs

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
 *
 * N4.10b: com [trackSettings] (o modo Automático), cada faixa tem os seus ajustes, trocados no mesmo quadro
 * que o ganho; na passagem suave a próxima já entra com os dela. Ajustes que chegam com a música tocando
 * podem deslizar a velocidade ([refreshTrackSettings]).
 *
 * N4.7c2: a passagem suave ([crossfadeSeconds], [nextHead]). Nos últimos segundos da música, a próxima
 * começa num segundo motor, lendo o começo dela já decodificado ([TrackHead]); a atual desce e a próxima
 * sobe, e a soma passa pela trava do volume geral (`Crossfade` no C++). Quando a atual acaba, o segundo
 * motor vira o principal (o reverb segue soando) e continua no começo decodificado enquanto os quadros
 * que o Media3 entrega e que já tocaram são pulados (achados amostra a amostra); quando o Media3 alcança,
 * volta a tocar o que ele entrega. Pulos, troca de faixa pela pessoa ou formato diferente: passagem normal.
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
    @Volatile private var settingsVersion = 0
    @Volatile private var speedGlideSeconds = 0.0
    private var appliedSettingsVersion = 0
    private var glide: SpeedGlide? = null
    @Volatile private var gainVersion = 0
    @Volatile private var gainGlideSeconds = TOGGLE_GLIDE_SECONDS
    private var appliedGainVersion = 0
    private val period = Timeline.Period()
    private val window = Timeline.Window()

    /** N4.7c2: duração da passagem suave pedida, em segundos (0 = desligada). */
    @Volatile var crossfadeSeconds: Double = 0.0

    /** N4.7c2: o começo da próxima música da fila, já decodificado (null = sem passagem suave). */
    @Volatile var nextHead: TrackHead? = null

    /** Para testes e diagnóstico: quantas passagens suaves começaram e quantas chegaram ao fim inteiras. */
    @Volatile var crossfadesStarted = 0
        private set
    @Volatile var crossfadesJoined = 0
        private set

    private var streamStartFrame = 0L // onde o fluxo começou na música (quadros)
    private var inputFrames = 0L // quadros de entrada desde o flush
    private var trackFrames = 0L // duração da música em quadros (0 = não se sabe)
    private var readOffset = 0.0 // posição de leitura do motor − posição na música (o começo decodificado da próxima)
    private var mapBase = 0.0 // onde o Media3 recomeçou a contar a posição sem zerar o motor (quadros da música)
    private var fade: Fade? = null
    private var outgoingEnded = false
    private var floatA: ByteBuffer = ByteBuffer.allocateDirect(0)
    private var floatB: ByteBuffer = ByteBuffer.allocateDirect(0)

    private enum class Phase { MIXING, HEAD, TAIL }

    /** A passagem em andamento: o motor e a mistura da faixa que entra. */
    private inner class Fade(val head: TrackHead, val engine: Long, val xf: Long) {
        var phase = Phase.MIXING
        val rainAttached = BooleanArray(2)
        /** Quadros da faixa que entra já entregues pelo Media3 (fase HEAD). */
        var mediaFrames = 0L
        /** Começo decodificado − fluxo do Media3, em quadros; null enquanto não achado. */
        var delta: Int? = null
        val match = ShortArray(MATCH_FRAMES * head.channels)
        var matchFrames = 0
        var firstLoud = -1
        var endPending = false
        /** O flush da troca veio com os dados da música que saiu; espera o da próxima. */
        var joinPending: AudioProcessor.StreamMetadata? = null
    }

    /** Chegou som (ou o fim) sem o flush da próxima: é a mesma música de novo, sem passagem. */
    private fun cancelPendingJoin() {
        val meta = fade?.joinPending ?: return
        abortFade()
        startStream(meta, itemOf(meta))
    }

    /**
     * N4.7b: o ganho de entrada de cada faixa (1 = como está). Chamado na linha do áudio, a cada faixa
     * que começa e depois de [refreshTrackGain]; tem que ser rápido e não travar.
     */
    @Volatile var trackGain: ((MediaItem) -> Float)? = null

    /**
     * N4.10b: os ajustes de cada faixa (null = os de [setSettings] para todas). Chamado na linha do áudio, como
     * [trackGain]: quando a faixa começa e depois de [refreshTrackSettings].
     */
    @Volatile var trackSettings: ((MediaItem) -> EngineSettings)? = null

    /**
     * Pede para reler os ajustes da faixa atual (vale a partir do próximo bloco). Com [glideSeconds], a
     * velocidade e o tom vão devagar até os novos, sem pulo; os efeitos já deslizam sozinhos no motor.
     */
    fun refreshTrackSettings(glideSeconds: Double = 0.0) {
        speedGlideSeconds = glideSeconds
        settingsVersion++
    }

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

    /** Ritmo pedido em [setSettings] (velocidade × tom), o que a música anda por segundo de som. */
    val rate: Double get() = requested.rate

    /** Ajustes pedidos agora (os que valem a partir do próximo bloco). */
    val settings: EngineSettings get() = requested

    /** Pode ser chamado de qualquer linha de execução; vale a partir do próximo bloco. */
    fun setSettings(settings: EngineSettings) {
        requested = settings
        refreshTrackSettings()
    }

    /** Volume da música medido para a chuva (LUFS aproximado), NaN antes da primeira medida (diagnóstico). */
    val musicLoudness: Double get() = if (handle != 0L) NativeEngine.musicLoudness(handle) else Double.NaN

    /** Ganho atual da chuva (0) ou da tempestade (1), para diagnóstico. */
    fun rainGain(kind: Int): Double = if (handle != 0L) NativeEngine.rainGain(handle, kind) else 0.0

    /** Só a velocidade e o tom, mantendo os efeitos. */
    fun setSpeed(speed: Float, detuneCents: Float) {
        setSettings(requested.copy(speed = speed, detuneCents = detuneCents))
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (!EngineFormats.isSupported(inputAudioFormat.encoding, inputAudioFormat.channelCount)) {
            return AudioProcessor.AudioFormat.NOT_SET // não suportado: o Media3 passa o áudio direto
        }
        return AudioProcessor.AudioFormat(inputAudioFormat.sampleRate, 2, C.ENCODING_PCM_16BIT)
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        val item = itemOf(streamMetadata)
        val f = fade
        if (f != null) {
            val sameFormat = inputAudioFormat == configured
            val isNext = item != null && item.mediaId == f.head.item.mediaId
            val pos = streamMetadata.positionOffsetUs
            if (f.phase == Phase.MIXING && outgoingEnded && sameFormat && pos == 0L) {
                if (item == null || isNext) {
                    joinIncoming(f, streamMetadata.takeIf { isNext })
                    return
                }
                if (item.mediaId == currentItem?.mediaId) {
                    // o primeiro flush da troca às vezes vem ainda com os dados da música que saiu (o da configuração
                    // nova); o da próxima vem logo depois. Se em vez disso chegar som, é a mesma música de novo
                    // (repetir ligado no fim da mistura): aí a passagem é cancelada e ela toca normal.
                    f.joinPending = streamMetadata
                    return
                }
            }
            if (f.phase != Phase.MIXING && sameFormat && isNext) {
                if (pos == 0L && f.mediaFrames == 0L) {
                    // o Media3 repete o flush da troca, agora com os dados da próxima
                    durationFrames(streamMetadata, inputAudioFormat.sampleRate).takeIf { it > 0 }?.let { trackFrames = it }
                    return
                }
                if (f.endPending && abs(pos * inputAudioFormat.sampleRate / 1_000_000L - f.mediaFrames) <= 1) {
                    // o Media3 refez a configuração no meio da música (fim do fluxo + flush no mesmo ponto): segue,
                    // e a posição dele passa a contar dali (o motor não é zerado, então o mapa desconta esse ponto)
                    f.endPending = false
                    mapBase = (pos * inputAudioFormat.sampleRate / 1_000_000L).toDouble()
                    map.reset(applied.rate)
                    map.change(0, NativeEngine.readPosition(handle) - readOffset - mapBase, applied.rate)
                    outFrames = 0
                    return
                }
            }
            abortFade()
        }
        startStream(streamMetadata, item)
    }

    /** Começo de um fluxo sem passagem: o motor zerado, nos ajustes de agora. */
    private fun startStream(streamMetadata: AudioProcessor.StreamMetadata, item: MediaItem?) {
        // a próxima virou a atual por outro caminho (um pulo): o começo dela não serve mais
        if (item != null && nextHead?.item?.mediaId == item.mediaId) nextHead = null
        outgoingEnded = false
        currentItem = item
        val format = inputAudioFormat
        if (format != configured || handle == 0L) {
            releaseEngine()
            handle = NativeEngine.create(format.sampleRate.toFloat(), format.channelCount, MAX_BLOCK_FRAMES)
            configured = format
            processedBlocks = 0
            rainAttached.fill(false)
            Log.i(TAG, "motor ligado: ${format.sampleRate} Hz, ${format.channelCount} canal(is) → estéreo 16 bits")
        }
        appliedSettingsVersion = settingsVersion
        glide = null
        applied = settingsFor(item)
        NativeEngine.setSpeed(handle, applied.speed, applied.detuneCents)
        sendEffects(applied)
        attachRain()
        NativeEngine.reset(handle) // começo ou pulo: zera caudas e a leitura, e entra direto nos ajustes
        appliedGainVersion = gainVersion
        NativeEngine.setInputGain(handle, gainForCurrent(), true, TOGGLE_GLIDE_SECONDS) // a faixa começa já no volume dela
        map.reset(applied.rate)
        outFrames = 0
        readOffset = 0.0
        mapBase = 0.0
        streamStartFrame = streamMetadata.positionOffsetUs * format.sampleRate / 1_000_000L
        inputFrames = 0
        trackFrames = durationFrames(streamMetadata, format.sampleRate)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        if (input.capacity() < bytes) input = ByteBuffer.allocateDirect(bytes * 2).order(ByteOrder.nativeOrder())
        input.clear()
        input.put(inputBuffer)
        input.flip()
        val frameBytes = 2 * inputAudioFormat.channelCount
        val frames = bytes / frameBytes
        cancelPendingJoin()
        val f = fade
        val written: Int
        if (f != null && f.phase == Phase.HEAD) {
            written = queueHead(f, frames)
        } else {
            applyRequestedSettings(frames)
            attachRain()
            if (appliedGainVersion != gainVersion) {
                appliedGainVersion = gainVersion
                NativeEngine.setInputGain(handle, gainForCurrent(), false, gainGlideSeconds)
            }
            ensureOutput(NativeEngine.maxOutputBytes(handle, bytes) + EXTRA_OUTPUT_BYTES)
            var out = 0
            var at = 0
            if (f == null) {
                val start = fadeStartIn(frames)
                if (start >= 0) {
                    if (start > 0) out += processNormal(0, start, out)
                    startFade(start)
                    at = start
                }
            }
            if (at < frames) {
                val g = fade
                out += when {
                    g == null -> processNormal(at, frames - at, out)
                    g.phase == Phase.MIXING -> processMixing(g, at, frames - at, out)
                    else -> processTail(g, at, frames - at, out)
                }
            }
            inputFrames += frames
            written = out
        }
        emit(written)
        processedBlocks++
    }

    override fun onQueueEndOfStream() {
        if (handle == 0L) return
        cancelPendingJoin()
        val f = fade
        if (f != null) {
            if (f.phase == Phase.MIXING) {
                // o fim da música que sai, ainda na mistura (com o volume dela perto de zero)
                val n = NativeEngine.finishFloat(handle, ensureFloatA(FINISH_FRAMES), FINISH_FRAMES)
                ensureOutput(n * 4 + 4)
                if (n > 0) emit(mixIncoming(f, n, floatA, 0))
                outgoingEnded = true
                return
            }
            if (f.phase == Phase.HEAD) {
                // na troca o Media3 pede o fim do fluxo de novo, e também quando refaz a configuração no meio da
                // música; nos dois casos vem um flush logo depois (que decide se a passagem segue)
                f.endPending = true
                return
            }
            finishFade(f) // TAIL: a rampa já acabou ou acaba aqui

        }
        val written = NativeEngine.finish(handle, ensureOutput(FINISH_BYTES), output.capacity())
        if (written > 0) emit(written)
    }

    // ---------- N4.7c2: passagem suave ----------

    /** Quadro deste bloco em que a passagem começa, ou −1 (sem passagem agora). */
    private fun fadeStartIn(frames: Int): Int {
        val seconds = crossfadeSeconds
        val head = nextHead
        if (seconds <= 0.0 || head == null || trackFrames <= 0L) return -1
        val format = inputAudioFormat
        if (head.sampleRate != format.sampleRate || head.channels != format.channelCount) return -1
        val sr = format.sampleRate.toDouble()
        val rate = applied.rate
        // como checkCrossfadeTrigger: no máximo 1/4 de cada música, e pelo menos meio segundo
        val nextSeconds = if (head.durationUs > 0) head.durationUs / 1e6 else head.frames / sr
        val fadeSeconds = minOf(seconds, trackFrames / sr / rate * 0.25, nextSeconds * 0.25)
        if (fadeSeconds < 0.5) return -1
        val pos = streamStartFrame + inputFrames
        val startFrame = trackFrames - fadeSeconds * rate * sr // na música
        if (pos + frames <= startFrame) return -1
        val remaining = trackFrames - pos
        if (remaining / rate <= 0.02 * sr) return -1 // tarde demais (um pulo para o fim)
        val offset = maxOf(0.0, Math.ceil(startFrame - pos)).toInt()
        if (offset >= frames) return -1
        pendingRampFrames = minOf(fadeSeconds * sr, (trackFrames - pos - offset) / rate)
        return offset
    }

    private var pendingRampFrames = 0.0

    private fun startFade(at: Int) {
        val head = nextHead ?: return
        val format = inputAudioFormat
        // a faixa que sai para de "tocar" para o chiado e a chuva (setSourcePlaying(false) do app antigo)
        sendEffects(applied.copy(tapeHiss = 0.0, rainLevel = 0.0, stormLevel = 0.0), handle)
        // daqui em diante, os ajustes são os da faixa que entra; a que sai termina como estava
        appliedSettingsVersion = settingsVersion
        glide = null
        applied = settingsFor(head.item)
        val engine = NativeEngine.create(format.sampleRate.toFloat(), format.channelCount, MAX_BLOCK_FRAMES)
        NativeEngine.setSpeed(engine, applied.speed, applied.detuneCents)
        sendEffects(applied, engine)
        NativeEngine.reset(engine)
        NativeEngine.setInputGain(engine, gainFor(head.item), true, TOGGLE_GLIDE_SECONDS)
        val xf = NativeEngine.crossfadeCreate(engine, head.pcm, head.frames, pendingRampFrames)
        val f = Fade(head, engine, xf)
        attachRain(engine, f.rainAttached)
        fade = f
        crossfadesStarted++
        Log.i(TAG, "passagem suave: ${"%.2f".format(pendingRampFrames / format.sampleRate)} s (bloco +$at)")
    }

    private fun abortFade() {
        val f = fade ?: return
        NativeEngine.crossfadeRelease(f.xf)
        if (f.engine != handle) NativeEngine.release(f.engine)
        fade = null
        Log.i(TAG, "passagem suave interrompida (fase ${f.phase})")
    }

    /** A música que saía acabou e o Media3 passou para a próxima: o segundo motor vira o principal. */
    private fun joinIncoming(f: Fade, meta: AudioProcessor.StreamMetadata?) {
        releaseEngine()
        handle = f.engine
        if (nextHead === f.head) nextHead = null // já usado: o serviço manda o da música seguinte
        rainAttached.indices.forEach { rainAttached[it] = f.rainAttached[it] }
        f.phase = Phase.HEAD
        currentItem = f.head.item
        outgoingEnded = false
        appliedGainVersion = gainVersion
        NativeEngine.setInputGain(handle, gainForCurrent(), false, TOGGLE_GLIDE_SECONDS)
        // a saída daqui em diante é o começo decodificado; na música, ele está em (leitura − delta)
        readOffset = 0.0
        mapBase = 0.0
        map.reset(applied.rate)
        map.change(0, NativeEngine.readPosition(handle), applied.rate)
        outFrames = 0
        streamStartFrame = 0
        inputFrames = 0
        val sr = inputAudioFormat.sampleRate
        trackFrames = meta?.let { durationFrames(it, sr) }?.takeIf { it > 0 } ?: (f.head.durationUs * sr / 1_000_000L)
    }

    /** A soma da faixa que sai (`a`, float, `frames` quadros) com a que entra, escrita em 16 bits em `outByte`. */
    private fun mixIncoming(f: Fade, frames: Int, a: ByteBuffer?, outByte: Int): Int {
        val b = ensureFloatB(frames)
        NativeEngine.crossfadePullHead(f.xf, b, frames)
        NativeEngine.crossfadeMix(f.xf, a, b, frames, outAt(outByte))
        return frames * 4
    }

    private fun processNormal(atFrame: Int, frames: Int, outByte: Int): Int {
        val fb = 2 * inputAudioFormat.channelCount
        return NativeEngine.process(handle, inAt(atFrame), frames * fb, outAt(outByte), output.capacity() - outByte)
    }

    private fun processMixing(f: Fade, atFrame: Int, frames: Int, outByte: Int): Int {
        val fb = 2 * inputAudioFormat.channelCount
        val cap = NativeEngine.maxOutputBytes(handle, frames * fb) / 4 + 1
        val n = NativeEngine.processFloat(handle, inAt(atFrame), frames * fb, ensureFloatA(cap), cap)
        return if (n > 0) mixIncoming(f, n, floatA, outByte) else 0
    }

    /** Depois de alcançar o Media3, até a rampa da faixa que entra terminar. */
    private fun processTail(f: Fade, atFrame: Int, frames: Int, outByte: Int): Int {
        if (NativeEngine.crossfadeRampDone(f.xf)) {
            finishFade(f)
            return processNormal(atFrame, frames, outByte)
        }
        val fb = 2 * inputAudioFormat.channelCount
        val cap = NativeEngine.maxOutputBytes(handle, frames * fb) / 4 + 1
        val n = NativeEngine.processFloat(handle, inAt(atFrame), frames * fb, ensureFloatB(cap), cap)
        if (n > 0) NativeEngine.crossfadeMix(f.xf, null, floatB, n, outAt(outByte))
        return n * 4
    }

    private fun finishFade(f: Fade) {
        NativeEngine.crossfadeRelease(f.xf)
        fade = null
        crossfadesJoined++
        Log.i(TAG, "passagem suave completa (começo decodificado − Media3: ${f.delta ?: 0} quadros)")
    }

    /**
     * Fase HEAD: o Media3 entrega a próxima desde o começo, mas um pedaço dela já tocou. Esses quadros são
     * pulados; enquanto isso sai o que vem do começo decodificado, num ritmo menor que o da entrada (metade),
     * para o Media3 alcançar. Quando ele chega ao ponto já tocado, a entrada volta a ser a dele.
     */
    private fun queueHead(f: Fade, frames: Int): Int {
        val fb = 2 * inputAudioFormat.channelCount
        val j = f.mediaFrames
        f.mediaFrames += frames
        inputFrames += frames
        if (f.delta == null) findDelta(f, frames)
        applyRequestedSettings(frames)
        attachRain()
        val delta = f.delta ?: 0
        val p = NativeEngine.crossfadeHeadConsumed(f.xf)
        val canJoin = f.delta != null || f.firstLoud < 0 // sem som ainda, o desvio não importa
        val rate = applied.rate
        if (canJoin && j + frames + delta > p) {
            var out = 0
            var s = (p - delta - j).toInt()
            ensureOutput(NativeEngine.maxOutputBytes(handle, frames * fb) + EXTRA_OUTPUT_BYTES + maxOf(0, -s) * 8)
            if (s < 0) {
                // o Media3 passou do ponto: entrega ao motor o que falta do começo decodificado
                val cap = (((-s) / rate) + 64).toInt()
                val n = NativeEngine.crossfadeFeedHead(f.xf, -s, ensureFloatB(cap), cap)
                if (n > 0) NativeEngine.crossfadeMix(f.xf, null, floatB, n, outAt(out))
                out += n * 4
                s = 0
            }
            if (readOffset != delta.toDouble()) {
                readOffset = delta.toDouble()
                map.change(outFrames + out / 4, NativeEngine.readPosition(handle) - readOffset - mapBase, rate)
            }
            f.phase = Phase.TAIL
            if (s < frames) out += processTail(f, s, frames - s, out)
            Log.i(TAG, "passagem suave: o Media3 alcançou o começo decodificado no quadro ${j + s} (pulou ${j + s})")
            return out
        }
        // ainda não: pula a entrada e toca o começo decodificado, mais devagar que ela chega
        if (f.delta != null && readOffset != delta.toDouble()) {
            readOffset = delta.toDouble()
            map.change(outFrames, NativeEngine.readPosition(handle) - readOffset - mapBase, rate)
        }
        val want = maxOf(1, (frames * HEAD_PACE / rate).toInt())
        ensureOutput(want * 4 + 4)
        val b = ensureFloatB(want)
        val got = NativeEngine.crossfadePullHead(f.xf, b, want)
        if (got <= 0) return 0 // o começo decodificado acabou antes do Media3 alcançar: um buraco curto
        NativeEngine.crossfadeMix(f.xf, null, b, got, outAt(0))
        return got * 4
    }

    /**
     * Acha o desvio entre o começo decodificado e o que o Media3 entrega (o Media3 tira o atraso do
     * codificador, o decodificador direto não): procura a primeira janela com som igual amostra a amostra.
     */
    private fun findDelta(f: Fade, frames: Int) {
        val ch = f.head.channels
        val take = minOf(frames, MATCH_FRAMES - f.matchFrames)
        if (take <= 0) {
            f.delta = 0 // silêncio longo demais no começo: segue sem desvio
            return
        }
        input.position(0)
        val shorts = input.asShortBuffer()
        shorts.get(f.match, f.matchFrames * ch, take * ch)
        if (f.firstLoud < 0) {
            for (k in f.matchFrames until f.matchFrames + take) {
                var loud = false
                for (c in 0 until ch) if (abs(f.match[k * ch + c].toInt()) > LOUD) loud = true
                if (loud) {
                    f.firstLoud = k
                    break
                }
            }
        }
        f.matchFrames += take
        val start = f.firstLoud
        if (start < 0 || f.matchFrames < start + MATCH_WINDOW) return
        val head = f.head
        var best = 0
        var bestCost = Long.MAX_VALUE
        for (d in -start..MAX_DELTA) {
            if (start + d + MATCH_WINDOW > head.frames) break
            var cost = 0L
            var k = 0
            while (k < MATCH_WINDOW && cost < bestCost) {
                for (c in 0 until ch) cost += abs(head.sample(start + d + k, c) - f.match[(start + k) * ch + c])
                k++
            }
            if (cost < bestCost) {
                bestCost = cost
                best = d
                if (cost == 0L) break
            }
        }
        var energy = 0L
        for (k in 0 until MATCH_WINDOW) for (c in 0 until ch) energy += abs(f.match[(start + k) * ch + c].toInt())
        f.delta = if (bestCost * 100 <= energy) best else 0
        Log.i(TAG, "passagem suave: desvio do começo decodificado ${f.delta} quadros (diferença ${bestCost}/$energy)")
    }

    private fun durationFrames(meta: AudioProcessor.StreamMetadata, sampleRate: Int): Long {
        val uid = meta.periodUid ?: return 0
        if (meta.timeline.isEmpty) return 0
        val index = meta.timeline.getIndexOfPeriod(uid)
        if (index == C.INDEX_UNSET) return 0
        meta.timeline.getPeriod(index, period)
        val us = meta.timeline.getWindow(period.windowIndex, window).durationUs
        return if (us == C.TIME_UNSET || us <= 0) 0 else us * sampleRate / 1_000_000L
    }

    private fun inAt(frame: Int): ByteBuffer {
        val fb = 2 * inputAudioFormat.channelCount
        return input.duplicate().apply { position(frame * fb) }.slice()
    }

    private fun outAt(byte: Int): ByteBuffer = if (byte == 0) output else output.duplicate().apply { position(byte) }.slice()

    private fun ensureFloatA(frames: Int): ByteBuffer {
        if (floatA.capacity() < frames * 8) floatA = ByteBuffer.allocateDirect(frames * 16).order(ByteOrder.nativeOrder())
        return floatA
    }

    private fun ensureFloatB(frames: Int): ByteBuffer {
        if (floatB.capacity() < frames * 8) floatB = ByteBuffer.allocateDirect(frames * 16).order(ByteOrder.nativeOrder())
        return floatB
    }

    /** Quanto da música (em µs) corresponde a `playoutUs` de som já saído desde o último flush. */
    fun mediaDurationUs(playoutUs: Long): Long {
        if (!isActive) return playoutUs
        val rate = inputAudioFormat.sampleRate.toLong()
        val frames = playoutUs * rate / 1_000_000L
        return (map.inputFramesAt(frames) * 1_000_000.0 / rate).toLong()
    }

    override fun onReset() {
        abortFade()
        releaseEngine()
        configured = null
    }

    private fun settingsFor(item: MediaItem?): EngineSettings = item?.let { trackSettings?.invoke(it) } ?: requested

    /** A velocidade a caminho da nova: anda um pouco por bloco, contado em quadros de entrada. */
    private class SpeedGlide(val from: EngineSettings, val to: EngineSettings, val frames: Double) {
        var done = 0.0

        fun step(inputFrames: Int): EngineSettings {
            done += inputFrames
            val t = (done / frames).toFloat()
            return if (t >= 1f) to else to.copy(
                speed = from.speed + (to.speed - from.speed) * t,
                detuneCents = from.detuneCents + (to.detuneCents - from.detuneCents) * t,
            )
        }
    }

    private fun applyRequestedSettings(frames: Int) {
        // na mistura, os ajustes novos valem para a faixa que entra; a que sai fica como estava (app antigo)
        val f = fade
        val mixing = f != null && f.phase == Phase.MIXING
        if (appliedSettingsVersion != settingsVersion) {
            appliedSettingsVersion = settingsVersion
            val next = settingsFor(if (mixing) f!!.head.item else currentItem)
            val seconds = speedGlideSeconds
            glide = if (next != (glide?.to ?: applied) || glide != null && seconds <= 0.0) {
                SpeedGlide(applied, next, maxOf(1.0, seconds * inputAudioFormat.sampleRate))
            } else {
                glide
            }
        }
        val g = glide ?: return
        val wanted = g.step(frames)
        if (wanted === g.to) glide = null
        val target = if (mixing) f!!.engine else handle
        if (wanted.rate != applied.rate) {
            if (target == handle) map.change(outFrames, NativeEngine.readPosition(handle) - readOffset - mapBase, wanted.rate)
            NativeEngine.setSpeed(target, wanted.speed, wanted.detuneCents)
        }
        if (!wanted.sameEffects(applied)) sendEffects(wanted, target)
        applied = wanted
    }

    private fun gainForCurrent(): Float = currentItem?.let { gainFor(it) } ?: 1f

    private fun gainFor(item: MediaItem): Float = trackGain?.invoke(item)?.takeIf { it.isFinite() && it >= 0f } ?: 1f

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
        val f = fade
        if (f != null && f.phase == Phase.MIXING) attachRain(f.engine, f.rainAttached) else attachRain(handle, rainAttached)
    }

    private fun attachRain(engine: Long, attached: BooleanArray) {
        val source = rain ?: return
        val s = applied
        for (kind in RainTextures.Kind.entries) {
            if (attached[kind.code]) continue
            val level = if (kind == RainTextures.Kind.RAIN) s.rainLevel else s.stormLevel
            if (!s.effectsOn || level <= 0.0) continue
            val texture = source.textureFor(kind, inputAudioFormat.sampleRate)
            if (texture != 0L) {
                NativeEngine.setRainTexture(engine, kind.code, texture)
                attached[kind.code] = true
                Log.i(TAG, "${kind.name.lowercase()} ligada no motor (nível $level, ${inputAudioFormat.sampleRate} Hz)")
            }
        }
    }

    private fun sendEffects(s: EngineSettings, engine: Long = handle) {
        NativeEngine.setEffects(
            engine, s.effectsOn, s.highPassHz, s.lowPassHz, s.bassBoostDb, s.midGainDb, s.trebleGainDb, s.saturation,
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
        private const val FINISH_FRAMES = 1024
        private const val EXTRA_OUTPUT_BYTES = 256 * 4

        /** Na fase HEAD sai metade do que entra (em tempo de música): o Media3 alcança o começo já tocado. */
        private const val HEAD_PACE = 0.5

        /** Procura do desvio: guarda até isto do que o Media3 entrega, janela comparada e desvio máximo. */
        private const val MATCH_FRAMES = 32768
        private const val MATCH_WINDOW = 1024
        private const val MAX_DELTA = 12288
        private const val LOUD = 32
        private const val TAG = "SlowCoreEngine"
    }
}

/** Regras de formato do motor, testáveis sem o Android. */
object EngineFormats {
    fun isSupported(encoding: Int, channelCount: Int): Boolean =
        encoding == C.ENCODING_PCM_16BIT && channelCount in 1..2
}
