package com.slowcore.studio.bubble

import android.content.Context
import com.slowcore.studio.EffectState
import com.slowcore.studio.SleepTimerSnapshot

/**
 * Fase 18 · N3.2b: a "porta" entre a Bolha e o tocador do app que a hospeda. A Bolha só fala com
 * o tocador por aqui: o app antigo implementa com a página no WebView (`LegacyBubbleHost`) e o
 * app nativo vai implementar com o motor dele. Cada app instala a sua ao iniciar
 * ([BubbleHost.install], no `Application.onCreate`), antes de qualquer serviço rodar.
 */
interface BubbleHost {
    /** Efeito atual do tocador do app (velocidade, ambientes, bloqueios com motivo). */
    val effectState: EffectState
    fun addEffectStateListener(listener: (EffectState) -> Unit)
    fun removeEffectStateListener(listener: (EffectState) -> Unit)

    /** Troca o preset de velocidade (id oficial). `false` = o tocador não está disponível. */
    fun setPreset(presetId: String): Boolean

    /** Liga ou desliga um ambiente (id de ambiente). `false` = o tocador não está disponível. */
    fun toggleAmbience(ambienceId: String): Boolean

    /** O app tem uma música carregada (sessão de mídia ativa), tocando ou pausada. */
    val hasAppSession: Boolean
    val isAppPlaying: Boolean
    val currentTrackTitle: String
    fun addPlaybackStateListener(listener: () -> Unit)
    fun removePlaybackStateListener(listener: () -> Unit)

    fun getSleepTimerState(): SleepTimerSnapshot
    fun addSleepTimerListener(listener: (SleepTimerSnapshot) -> Unit)
    fun removeSleepTimerListener(listener: (SleepTimerSnapshot) -> Unit)
    fun startSleepTimerMinutes(minutes: Int): Boolean
    fun startSleepTimerEndOfTrack(): Boolean
    fun cancelSleepTimer(): Boolean

    /** Abre o app para ouvir a música de outro app com o efeito escolhido na Bolha. */
    fun openWebHandoff(context: Context, handoff: WebHandoff, label: String)

    /** Sem app instalado: nada toca e nenhum comando é aceito. */
    object None : BubbleHost {
        override val effectState: EffectState get() = EffectState.EMPTY
        override fun addEffectStateListener(listener: (EffectState) -> Unit) = Unit
        override fun removeEffectStateListener(listener: (EffectState) -> Unit) = Unit
        override fun setPreset(presetId: String) = false
        override fun toggleAmbience(ambienceId: String) = false
        override val hasAppSession: Boolean get() = false
        override val isAppPlaying: Boolean get() = false
        override val currentTrackTitle: String get() = ""
        override fun addPlaybackStateListener(listener: () -> Unit) = Unit
        override fun removePlaybackStateListener(listener: () -> Unit) = Unit
        override fun getSleepTimerState(): SleepTimerSnapshot = SleepTimerSnapshot.OFF
        override fun addSleepTimerListener(listener: (SleepTimerSnapshot) -> Unit) = Unit
        override fun removeSleepTimerListener(listener: (SleepTimerSnapshot) -> Unit) = Unit
        override fun startSleepTimerMinutes(minutes: Int) = false
        override fun startSleepTimerEndOfTrack() = false
        override fun cancelSleepTimer() = false
        override fun openWebHandoff(context: Context, handoff: WebHandoff, label: String) = Unit
    }

    companion object {
        @Volatile
        var current: BubbleHost = None
            private set

        fun install(host: BubbleHost) {
            current = host
        }
    }
}
