package com.slowcore.studio

import java.util.concurrent.CopyOnWriteArraySet

object MediaControlBridge {
    const val COMMAND_PLAY = "play"
    const val COMMAND_PAUSE = "pause"
    const val COMMAND_STOP = "stop"
    const val COMMAND_TOGGLE = "toggle"
    /** Fase 10: botão Repetir (liga "Repetir música" ou desliga a repetição). */
    const val COMMAND_TOGGLE_REPEAT = "toggleRepeat"
    /** Etapa 10.8: próxima, anterior e barrinha de tempo ("seekTo:milissegundos"). */
    const val COMMAND_NEXT = "next"
    const val COMMAND_PREVIOUS = "previous"
    const val COMMAND_SEEK_TO = "seekTo"
    /** Fase 11: comandos da Bolha Flutuante ("setPreset:<id>" / "toggleAmbience:<id>"). */
    const val COMMAND_SET_PRESET = "setPreset"
    const val COMMAND_TOGGLE_AMBIENCE = "toggleAmbience"
    /** Etapa 14.4: timer para dormir ("sleepStop:<segundos>" / "sleepCancel"). */
    const val COMMAND_SLEEP_STOP = "sleepStop"
    const val COMMAND_SLEEP_CANCEL = "sleepCancel"
    /** Etapa P5.1: redução suave de ganho durante AudioFocus duck ("setDuck:<0..100>"). */
    const val COMMAND_SET_DUCK = "setDuck"

    @Volatile
    private var listener: ((String) -> Unit)? = null

    @Volatile
    var effectState: EffectState = EffectState.EMPTY
        private set

    private val effectListeners = CopyOnWriteArraySet<(EffectState) -> Unit>()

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

    fun updateEffectState(next: EffectState) {
        if (effectState == next) return
        effectState = next
        for (item in effectListeners) {
            item.invoke(next)
        }
    }

    fun resetEffectState() {
        updateEffectState(EffectState.EMPTY)
    }

    fun addEffectStateListener(listener: (EffectState) -> Unit) {
        effectListeners.add(listener)
    }

    fun removeEffectStateListener(listener: (EffectState) -> Unit) {
        effectListeners.remove(listener)
    }
}
