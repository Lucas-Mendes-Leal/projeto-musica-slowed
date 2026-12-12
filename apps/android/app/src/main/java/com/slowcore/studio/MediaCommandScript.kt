package com.slowcore.studio

/**
 * Transforma o comando da notificação na chamada que a página entende. Só passam comandos
 * conhecidos e, no `seekTo`, um número inteiro de milissegundos: nada de texto livre no JavaScript.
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
    )

    fun seekCommand(positionMs: Long): String =
        "${MediaControlBridge.COMMAND_SEEK_TO}:${positionMs.coerceAtLeast(0)}"

    fun build(command: String): String? {
        if (command in SIMPLE_COMMANDS) {
            return "window.__SLOWCORE_ANDROID_CONTROL__?.$command?.()"
        }
        val parts = command.split(':')
        if (parts.size != 2 || parts[0] != MediaControlBridge.COMMAND_SEEK_TO) return null
        val ms = parts[1].toLongOrNull()?.takeIf { it >= 0 } ?: return null
        return "window.__SLOWCORE_ANDROID_CONTROL__?.seekTo?.($ms / 1000)"
    }
}
