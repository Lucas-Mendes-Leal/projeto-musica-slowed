package com.slowcore.studio

object MediaControlBridge {
    const val COMMAND_PLAY = "play"
    const val COMMAND_PAUSE = "pause"
    const val COMMAND_TOGGLE = "toggle"
    const val COMMAND_STOP = "stop"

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
