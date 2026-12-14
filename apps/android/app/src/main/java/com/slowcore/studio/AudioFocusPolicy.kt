package com.slowcore.studio

import android.media.AudioManager

internal enum class AudioFocusAction {
    PAUSE,
    RESUME,
    DUCK,
    UNDUCK,
}

internal data class AudioFocusState(
    val hasFocus: Boolean = false,
    val pausedByTransientLoss: Boolean = false,
    val isDucked: Boolean = false,
)

internal data class AudioFocusDecision(
    val state: AudioFocusState,
    val actions: List<AudioFocusAction>,
)

/**
 * Política pura para `ACTION_AUDIO_BECOMING_NOISY` e eventos de `AudioFocus`.
 *
 * Isola o player offline (`SOURCE_LOCAL`) das abas web (`SOURCE_WEB`): no `YouTube`/WebView o
 * próprio Chromium adquire foco de áudio no mesmo processo, e pedir outro `AUDIOFOCUS_GAIN`
 * em paralelo faria o vídeo se autopausar.
 */
internal object AudioFocusPolicy {
    const val DUCK_GAIN_PERCENT = 25
    const val FULL_GAIN_PERCENT = 100

    fun shouldManageSystemAudioFocus(isLocalSource: Boolean): Boolean = isLocalSource

    fun onFocusGranted(state: AudioFocusState): AudioFocusState =
        state.copy(hasFocus = true, pausedByTransientLoss = false, isDucked = false)

    fun onFocusAbandoned(state: AudioFocusState): AudioFocusDecision {
        val actions = if (state.isDucked) listOf(AudioFocusAction.UNDUCK) else emptyList()
        return AudioFocusDecision(AudioFocusState(), actions)
    }

    fun onUserManualPause(state: AudioFocusState): AudioFocusDecision {
        val actions = if (state.isDucked) listOf(AudioFocusAction.UNDUCK) else emptyList()
        return AudioFocusDecision(
            state.copy(pausedByTransientLoss = false, isDucked = false),
            actions,
        )
    }

    fun onUserManualPlay(state: AudioFocusState): AudioFocusDecision {
        val actions = if (state.isDucked) listOf(AudioFocusAction.UNDUCK) else emptyList()
        return AudioFocusDecision(
            state.copy(pausedByTransientLoss = false, isDucked = false),
            actions,
        )
    }

    fun onBecomingNoisy(state: AudioFocusState, isPlaying: Boolean): AudioFocusDecision {
        if (!isPlaying) {
            return AudioFocusDecision(
                state.copy(pausedByTransientLoss = false),
                emptyList(),
            )
        }
        val actions = buildList {
            if (state.isDucked) add(AudioFocusAction.UNDUCK)
            add(AudioFocusAction.PAUSE)
        }
        return AudioFocusDecision(
            state.copy(pausedByTransientLoss = false, isDucked = false),
            actions,
        )
    }

    fun onAudioFocusChange(
        state: AudioFocusState,
        focusChange: Int,
        isPlaying: Boolean,
    ): AudioFocusDecision {
        return when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                val actions = buildList {
                    if (state.isDucked) add(AudioFocusAction.UNDUCK)
                    if (isPlaying) add(AudioFocusAction.PAUSE)
                }
                AudioFocusDecision(
                    AudioFocusState(hasFocus = false, pausedByTransientLoss = false, isDucked = false),
                    actions,
                )
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                val actions = buildList {
                    if (state.isDucked) add(AudioFocusAction.UNDUCK)
                    if (isPlaying) add(AudioFocusAction.PAUSE)
                }
                AudioFocusDecision(
                    AudioFocusState(
                        hasFocus = false,
                        pausedByTransientLoss = isPlaying,
                        isDucked = false,
                    ),
                    actions,
                )
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (!isPlaying) {
                    AudioFocusDecision(state, emptyList())
                } else {
                    AudioFocusDecision(
                        state.copy(isDucked = true),
                        listOf(AudioFocusAction.DUCK),
                    )
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                val actions = buildList {
                    if (state.isDucked) add(AudioFocusAction.UNDUCK)
                    if (state.pausedByTransientLoss && !isPlaying) add(AudioFocusAction.RESUME)
                }
                AudioFocusDecision(
                    AudioFocusState(hasFocus = true, pausedByTransientLoss = false, isDucked = false),
                    actions,
                )
            }
            else -> AudioFocusDecision(state, emptyList())
        }
    }
}
