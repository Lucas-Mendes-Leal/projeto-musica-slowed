package com.slowcore.studio.studio

import android.media.audiofx.DynamicsProcessing
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * Silencia o som que o app de música manda para o alto-falante, sem mexer na cópia:
 * DynamicsProcessing com ganho de entrada de -200 dB na sessão de áudio dele (mesma ideia do
 * RootlessJamesDSP). A sessão 0 (mix global) é recusada, porque calaria o próprio SlowCore.
 * Usado pelo Modo Estúdio (5C.4.1) e pelo laboratório da versão de teste (5C.2).
 */
@RequiresApi(Build.VERSION_CODES.P)
class SessionMuter(private val sessionId: Int) {
    private var effect: DynamicsProcessing? = null

    val isMuted: Boolean
        get() = effect?.enabled == true

    /** Cria o efeito já com -200 dB, ainda desligado (a parte demorada, antes de tocar). */
    fun prepare() {
        obtain().enabled = false
    }

    fun mute(): Boolean {
        val current = obtain()
        current.setInputGainAllChannelsTo(MUTE_GAIN_DB)
        current.enabled = true
        return current.enabled && current.hasControl()
    }

    private fun obtain(): DynamicsProcessing {
        require(sessionId > 0) { "sessão $sessionId não pode ser silenciada (0 = mix global)" }
        return effect ?: DynamicsProcessing(
            Int.MAX_VALUE,
            sessionId,
            DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                2,
                false, 0,
                false, 0,
                false, 0,
                false,
            ).setInputGainAllChannelsTo(MUTE_GAIN_DB).build(),
        ).also { effect = it }
    }

    fun unmute() {
        effect?.enabled = false
    }

    fun release() {
        runCatching { effect?.enabled = false }
        runCatching { effect?.release() }
        effect = null
    }

    companion object {
        const val MUTE_GAIN_DB = -200f
    }
}
