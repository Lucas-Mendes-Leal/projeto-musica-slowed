package com.slowcore.studio

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Fase 10 · "Repetir música" e "Repetir trecho", as mesmas regras de
 * `apps/extension/src/shared/loopRange.ts` (motor web), em Kotlin para o app nativo (N4.1c).
 * Tempos sempre em segundos da música original.
 */
data class LoopSection(val start: Double, val end: Double)

data class LoopState(
    /** Ao acabar, a música recomeça do zero. */
    val repeatTrack: Boolean = false,
    /** Trecho marcado; `null` quando nada foi marcado. */
    val section: LoopSection? = null,
    /** O trecho só repete quando está ligado; marcado e desligado, fica guardado. */
    val sectionActive: Boolean = false,
) {
    /** Algo para repetir está ligado (música inteira ou trecho)? */
    val engaged: Boolean get() = repeatTrack || (sectionActive && section != null)

    /** O trecho que está repetindo agora, ou `null`. */
    val activeSection: LoopSection? get() = if (sectionActive) section else null

    companion object {
        val EMPTY = LoopState()
    }
}

enum class LoopPoint { START, END }

object LoopRange {
    /** Trecho mínimo: menos que isso vira um "gaguejo" e não uma repetição. */
    const val MIN_SECTION_SECONDS = 1.0

    /** Folga antes do fim do trecho: o relógio do player anda aos saltos. */
    const val SECTION_END_MARGIN_SECONDS = 0.05

    private fun knownDuration(duration: Double?): Double? = duration?.takeIf { it.isFinite() && it > 0 }

    /**
     * Arruma um trecho: troca início e fim se vierem invertidos, mantém dentro da música e garante
     * pelo menos 1 s. Devolve `null` se não der para formar um trecho.
     */
    fun normalizeSection(start: Double, end: Double, duration: Double? = null): LoopSection? {
        if (!start.isFinite() || !end.isFinite()) return null
        val total = knownDuration(duration)
        if (total != null && total < MIN_SECTION_SECONDS) return null
        var a = max(0.0, min(start, end))
        var b = max(0.0, max(start, end))
        if (total != null) {
            a = min(a, total)
            b = min(b, total)
        }
        if (b - a < MIN_SECTION_SECONDS) {
            b = a + MIN_SECTION_SECONDS
            if (total != null && b > total) {
                b = total
                a = max(0.0, total - MIN_SECTION_SECONDS)
            }
        }
        return LoopSection(roundMs(a), roundMs(b))
    }

    private fun roundMs(value: Double): Double = (value * 1000).roundToLong() / 1000.0

    /** Hora de voltar ao início do trecho? Sim quando chegou (ou passou) no fim do trecho. */
    fun shouldJumpToSectionStart(currentTime: Double, section: LoopSection?): Boolean {
        if (section == null || !currentTime.isFinite()) return false
        return currentTime >= section.end - SECTION_END_MARGIN_SECONDS
    }

    /** O tempo está fora do trecho (antes do início ou depois do fim)? */
    fun isOutsideSection(currentTime: Double, section: LoopSection?): Boolean {
        if (section == null || !currentTime.isFinite()) return false
        return currentTime < section.start || shouldJumpToSectionStart(currentTime, section)
    }

    /**
     * Marca o início ou o fim do trecho com o tempo atual.
     * - Marcar o início sem fim (ou depois do fim antigo) leva o fim para o final da música.
     * - Marcar o fim sem início usa o começo da música e liga a repetição do trecho.
     */
    fun applyLoopPoint(state: LoopState, point: LoopPoint, time: Double, duration: Double? = null): LoopState {
        if (!time.isFinite()) return state
        val total = knownDuration(duration)
        val current = state.section
        if (point == LoopPoint.START) {
            val fallbackEnd = total ?: (time + MIN_SECTION_SECONDS)
            val end = if (current != null && current.end > time) current.end else fallbackEnd
            val section = normalizeSection(time, end, duration) ?: return state
            return state.copy(section = section)
        }
        val start = current?.start ?: 0.0
        val section = normalizeSection(start, time, duration) ?: return state
        return state.copy(section = section, sectionActive = true)
    }

    /** O tempo do início ou do fim, como aparece no campo; vazio sem trecho. */
    fun formatSectionPoint(state: LoopState, point: LoopPoint): String {
        val section = state.section ?: return ""
        return formatClock(if (point == LoopPoint.START) section.start else section.end)
    }

    /**
     * A pessoa digitou um tempo no início ou no fim (N5.1d). `null` quando não há nada a mudar: texto igual ao
     * mostrado (não arredonda o que foi marcado), vazio ou inválido. Digitar não liga a repetição sozinho.
     */
    fun applyTypedLoopTime(state: LoopState, point: LoopPoint, text: String, duration: Double? = null): LoopState? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed == formatSectionPoint(state, point)) return null
        val seconds = parseClock(trimmed) ?: return null
        val next = applyLoopPoint(state, point, seconds, duration)
        if (next.section == state.section) return null
        return next.copy(sectionActive = state.sectionActive && next.section != null)
    }

    private val WHOLE = Regex("[0-9]+")
    private val SECONDS = Regex("[0-9]+(\\.[0-9]+)?")

    /** Lê "65", "1:05", "1:05,5" ou "1:02:05"; `null` se não for um tempo. */
    fun parseClock(text: String): Double? {
        val parts = text.trim().replaceFirst(',', '.').split(':')
        if (parts.size > 3) return null
        var total = 0.0
        parts.forEachIndexed { i, part ->
            if (!(if (i == parts.lastIndex) SECONDS else WHOLE).matches(part)) return null
            val value = part.toDouble()
            if (i > 0 && value >= 60) return null
            total = total * 60 + value
        }
        return total.takeIf { it.isFinite() }
    }

    /** 65.4 → "1:05"; 3725 → "1:02:05". Valores inválidos viram "0:00". */
    fun formatClock(seconds: Double): String {
        val total = if (seconds.isFinite() && seconds > 0) seconds.toLong() else 0L
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    /** Resumo do botão "Trecho": "Escolher", "0:10–0:30 · ligado" ou "0:10–0:30 · desligado". */
    fun formatSectionSummary(state: LoopState): String {
        val section = state.section ?: return "Escolher"
        val range = "${formatClock(section.start)}–${formatClock(section.end)}"
        return if (state.sectionActive) "$range · ligado" else "$range · desligado"
    }
}
