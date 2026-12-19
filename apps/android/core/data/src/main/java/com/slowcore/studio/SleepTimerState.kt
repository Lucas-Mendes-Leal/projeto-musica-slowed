package com.slowcore.studio

import org.json.JSONObject
import kotlin.math.ceil

enum class SleepTimerMode {
    OFF,
    DURATION,
    END_OF_TRACK,
}

enum class SleepTimerTickAction {
    NONE,
    START_FADE,
    FINISH_PAUSE,
}

/**
 * Etapa 14.4: retrato imutável do timer para dormir controlado pelo [MediaPlaybackService].
 * Os prazos usam `elapsedRealtime` monotônico para não atrasar com a tela apagada.
 */
data class SleepTimerSnapshot(
    val mode: SleepTimerMode = SleepTimerMode.OFF,
    val totalDurationMs: Long = 0L,
    val endAtElapsedMs: Long = 0L,
    val fadeStarted: Boolean = false,
    val armedTrackTitle: String = "",
) {
    val active: Boolean
        get() = mode != SleepTimerMode.OFF

    fun remainingMs(nowElapsedMs: Long): Long {
        if (mode != SleepTimerMode.DURATION) return 0L
        return (endAtElapsedMs - nowElapsedMs).coerceAtLeast(0L)
    }

    fun modeWireValue(): String = when (mode) {
        SleepTimerMode.OFF -> "off"
        SleepTimerMode.DURATION -> "duration"
        SleepTimerMode.END_OF_TRACK -> "end-of-track"
    }

    fun toJson(nowElapsedMs: Long): String {
        return JSONObject().apply {
            put("mode", modeWireValue())
            put("active", active)
            put("remainingMs", remainingMs(nowElapsedMs))
            put("totalDurationMs", totalDurationMs.coerceAtLeast(0L))
            put("fadeStarted", fadeStarted)
        }.toString()
    }

    companion object {
        val OFF = SleepTimerSnapshot()
    }
}

object SleepTimerLogic {
    const val MIN_CUSTOM_MINUTES = 1
    const val MAX_CUSTOM_MINUTES = 480
    const val FADE_DURATION_SECONDS = 20
    const val FADE_DURATION_MS = FADE_DURATION_SECONDS * 1_000L
    val PRESET_MINUTES = listOf(15, 30, 60)

    /** O tempo digitado (N5.1d), de 1 a 480 minutos; `null` se não valer. */
    fun parseCustomMinutes(raw: String): Int? =
        raw.trim().takeIf { it.matches(Regex("[0-9]+")) }?.toIntOrNull()?.takeIf { it in MIN_CUSTOM_MINUTES..MAX_CUSTOM_MINUTES }

    fun startMinutes(minutes: Int, nowElapsedMs: Long): SleepTimerSnapshot? {
        if (minutes < MIN_CUSTOM_MINUTES || minutes > MAX_CUSTOM_MINUTES) {
            return null
        }
        val durationMs = minutes * 60_000L
        return SleepTimerSnapshot(
            mode = SleepTimerMode.DURATION,
            totalDurationMs = durationMs,
            endAtElapsedMs = nowElapsedMs + durationMs,
            fadeStarted = false,
            armedTrackTitle = "",
        )
    }

    fun startEndOfTrack(currentTrackTitle: String): SleepTimerSnapshot {
        return SleepTimerSnapshot(
            mode = SleepTimerMode.END_OF_TRACK,
            totalDurationMs = 0L,
            endAtElapsedMs = 0L,
            fadeStarted = false,
            armedTrackTitle = currentTrackTitle.trim(),
        )
    }

    fun evaluateTick(
        state: SleepTimerSnapshot,
        nowElapsedMs: Long,
    ): Pair<SleepTimerSnapshot, SleepTimerTickAction> {
        if (state.mode != SleepTimerMode.DURATION) {
            return state to SleepTimerTickAction.NONE
        }
        val remaining = state.remainingMs(nowElapsedMs)
        if (remaining <= 0L) {
            return SleepTimerSnapshot.OFF to SleepTimerTickAction.FINISH_PAUSE
        }
        if (!state.fadeStarted && remaining <= FADE_DURATION_MS) {
            return state.copy(fadeStarted = true) to SleepTimerTickAction.START_FADE
        }
        return state to SleepTimerTickAction.NONE
    }

    fun fadeSecondsFor(remainingMs: Long): Int {
        return ceil(remainingMs / 1000.0).toInt().coerceIn(1, FADE_DURATION_SECONDS)
    }

    fun evaluateTrackEnded(state: SleepTimerSnapshot): Pair<SleepTimerSnapshot, Boolean> {
        if (state.mode != SleepTimerMode.END_OF_TRACK) {
            return state to false
        }
        return SleepTimerSnapshot.OFF to true
    }

    fun evaluateTrackTitleChanged(
        state: SleepTimerSnapshot,
        newTitle: String,
    ): Pair<SleepTimerSnapshot, Boolean> {
        if (state.mode != SleepTimerMode.END_OF_TRACK) {
            return state to false
        }
        val cleanNew = newTitle.trim()
        if (cleanNew.isEmpty()) {
            return state to false
        }
        if (state.armedTrackTitle.isEmpty()) {
            return state.copy(armedTrackTitle = cleanNew) to false
        }
        if (state.armedTrackTitle != cleanNew) {
            return SleepTimerSnapshot.OFF to true
        }
        return state to false
    }

    fun formatRemaining(remainingMs: Long): String {
        val totalSeconds = ceil(remainingMs.coerceAtLeast(0L) / 1000.0).toLong()
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%02d:%02d".format(minutes, seconds)
        }
    }
}
