package com.slowcore.studio

/**
 * Transforma o comando da notificação ou da Bolha na chamada que a página entende. Só passam
 * comandos conhecidos, números inteiros em `seekTo` e ids do catálogo oficial em `setPreset` /
 * `toggleAmbience`: nada de texto livre no JavaScript.
 */
object MediaCommandScript {
    private val SIMPLE_COMMANDS = setOf(
        MediaControlBridge.COMMAND_PLAY,
        MediaControlBridge.COMMAND_PAUSE,
        MediaControlBridge.COMMAND_TOGGLE,
        MediaControlBridge.COMMAND_STOP,
        MediaControlBridge.COMMAND_TOGGLE_REPEAT,
        MediaControlBridge.COMMAND_NEXT,
        MediaControlBridge.COMMAND_PREVIOUS,
        MediaControlBridge.COMMAND_SLEEP_STOP,
        MediaControlBridge.COMMAND_SLEEP_CANCEL,
    )

    const val MAX_SLEEP_FADE_SECONDS = 60

    fun seekCommand(positionMs: Long): String =
        "${MediaControlBridge.COMMAND_SEEK_TO}:${positionMs.coerceAtLeast(0)}"

    fun setPresetCommand(presetId: String): String? =
        if (EffectState.isOfficialPresetId(presetId)) {
            "${MediaControlBridge.COMMAND_SET_PRESET}:$presetId"
        } else {
            null
        }

    fun toggleAmbienceCommand(ambienceId: String): String? =
        if (EffectState.isAmbiencePresetId(ambienceId)) {
            "${MediaControlBridge.COMMAND_TOGGLE_AMBIENCE}:$ambienceId"
        } else {
            null
        }

    fun sleepStopCommand(fadeSeconds: Int = SleepTimerLogic.FADE_DURATION_SECONDS): String {
        val clamped = fadeSeconds.coerceIn(0, MAX_SLEEP_FADE_SECONDS)
        return "${MediaControlBridge.COMMAND_SLEEP_STOP}:$clamped"
    }

    fun setDuckCommand(percent: Int): String =
        "${MediaControlBridge.COMMAND_SET_DUCK}:${percent.coerceIn(0, 100)}"

    fun build(command: String): String? {
        if (command in SIMPLE_COMMANDS) {
            return "window.__SLOWCORE_ANDROID_CONTROL__?.$command?.()"
        }
        val parts = command.split(':')
        if (parts.size != 2) return null
        val action = parts[0]
        val arg = parts[1]
        return when (action) {
            MediaControlBridge.COMMAND_SEEK_TO -> {
                val ms = arg.toLongOrNull()?.takeIf { it >= 0 } ?: return null
                "window.__SLOWCORE_ANDROID_CONTROL__?.seekTo?.($ms / 1000)"
            }
            MediaControlBridge.COMMAND_SET_PRESET -> {
                if (!EffectState.isOfficialPresetId(arg)) return null
                "window.__SLOWCORE_ANDROID_CONTROL__?.setPreset?.('$arg')"
            }
            MediaControlBridge.COMMAND_TOGGLE_AMBIENCE -> {
                if (!EffectState.isAmbiencePresetId(arg)) return null
                "window.__SLOWCORE_ANDROID_CONTROL__?.toggleAmbience?.('$arg')"
            }
            MediaControlBridge.COMMAND_SLEEP_STOP -> {
                val secs = arg.toIntOrNull()?.takeIf { it in 0..MAX_SLEEP_FADE_SECONDS } ?: return null
                "window.__SLOWCORE_ANDROID_CONTROL__?.sleepStop?.($secs)"
            }
            MediaControlBridge.COMMAND_SET_DUCK -> {
                val pct = arg.toIntOrNull()?.takeIf { it in 0..100 } ?: return null
                "window.__SLOWCORE_ANDROID_CONTROL__?.setDuck?.($pct / 100)"
            }
            else -> null
        }
    }
}
