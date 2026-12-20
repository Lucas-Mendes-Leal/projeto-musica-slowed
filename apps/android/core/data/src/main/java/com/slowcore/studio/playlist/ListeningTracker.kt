package com.slowcore.studio.playlist

import kotlin.math.floor
import kotlin.math.roundToInt

/** Um pedaço do que foi ouvido, pronto para o `PlayHistoryStore`. [counted]: aqui a música passou a valer como ouvida. */
data class ListeningChunk(
    val trackId: String,
    val effectId: String,
    val effectLabel: String,
    val seconds: Int,
    val counted: Boolean,
)

/**
 * N5.5a: conta o que se ouve, com as regras do app antigo (`playHistoryTracker.ts`). A música vale como ouvida uma vez,
 * depois de 30 s ou da metade dela; o tempo é o de verdade (com o efeito, não o da música) e fica separado por efeito.
 * Pausas e pulos não contam. Não é para várias linhas ao mesmo tempo.
 */
class ListeningTracker(
    private val flushEverySeconds: Double = DEFAULT_FLUSH_SECONDS,
    private val onChunk: (ListeningChunk) -> Unit,
) {
    private var trackId: String? = null
    private var effectId = ORIGINAL_ID
    private var effectLabel = ORIGINAL_LABEL
    private var counted = false
    private var pending = 0.0
    private var position = 0.0
    private var playing = false

    /** Segundos da música já tocados desde que ela entrou. */
    var activeSeconds = 0.0
        private set

    /** Uma música entrou (a mesma de novo também recomeça a conta); `null` = nada que se guarde. */
    fun track(id: String?) {
        flush()
        trackId = id?.trim()?.ifEmpty { null }
        counted = false
        activeSeconds = 0.0
        pending = 0.0
        position = 0.0
        playing = false
    }

    /** O que já foi ouvido fica com o efeito de antes. */
    fun effect(id: String, label: String) {
        if (id == effectId && label == effectLabel) return
        flush()
        effectId = id
        effectLabel = label
    }

    /** Onde a música está agora; [rate] = a velocidade com que ela chegou até aqui. */
    fun at(isPlaying: Boolean, seconds: Double, durationSeconds: Double, rate: Double = 1.0) {
        val now = if (seconds.isFinite()) seconds.coerceAtLeast(0.0) else 0.0
        val step = if (isPlaying && playing) now - position else 0.0
        val stopped = playing && !isPlaying
        playing = isPlaying
        position = now
        if (stopped) flush()
        if (trackId == null || step <= 0 || step > MAX_STEP_SECONDS) return
        pending += step / (if (rate.isFinite()) rate.coerceIn(0.5, 2.0) else 1.0)
        if (!counted) {
            activeSeconds += step
            if (shouldCountPlay(activeSeconds, durationSeconds)) {
                counted = true
                emit(floor(pending).toInt(), counted = true)
                return
            }
        }
        if (pending >= flushEverySeconds) emit(floor(pending).toInt(), counted = false)
    }

    /** A música foi para outro ponto: o caminho até lá não foi ouvido. */
    fun jump(seconds: Double) {
        position = seconds
    }

    /** Entrega o que falta guardar. */
    fun flush() {
        emit(pending.roundToInt(), counted = false)
    }

    private fun emit(seconds: Int, counted: Boolean) {
        val id = trackId ?: return
        if (seconds < 1 && !counted) return
        pending = (pending - seconds).coerceAtLeast(0.0)
        onChunk(ListeningChunk(id, effectId, effectLabel, seconds, counted))
    }

    companion object {
        const val ORIGINAL_ID = "original"
        const val ORIGINAL_LABEL = "Original (sem efeito)"
        const val DEFAULT_FLUSH_SECONDS = 15.0
        private const val MAX_STEP_SECONDS = 5.0
    }
}
