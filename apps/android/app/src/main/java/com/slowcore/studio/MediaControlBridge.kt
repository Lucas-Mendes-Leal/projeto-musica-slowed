package com.slowcore.studio

object MediaControlBridge {
    const val COMMAND_PLAY = "play"
    const val COMMAND_PAUSE = "pause"
    const val COMMAND_TOGGLE = "toggle"
    const val COMMAND_STOP = "stop"
    /** Fase 10: botão Repetir (liga "Repetir música" ou desliga a repetição). */
    const val COMMAND_TOGGLE_REPEAT = "toggleRepeat"
    /** Etapa 10.8: próxima, anterior e barrinha de tempo ("seekTo:milissegundos"). */
    const val COMMAND_NEXT = "next"
    const val COMMAND_PREVIOUS = "previous"
    const val COMMAND_SEEK_TO = "seekTo"

    @Volatile
    private var listener: ((String) -> Unit)? = null

    fun register(handler: (String) -> Unit) {
        listener = handler
    }

    fun unregister(handler: ((String) -> Unit)? = null) {
        if (handler == null || listener === handler) {
            listener = null
        }
    }

    fun dispatch(command: String): Boolean {
        val current = listener ?: return false
        current.invoke(command)
        return true
    }
}
