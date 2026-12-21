package com.slowcore.nativo.bubble

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.slowcore.core.presets.AmbienceMix
import com.slowcore.core.presets.PresetCatalog
import com.slowcore.nativo.playback.PlayerConnection
import com.slowcore.nativo.playback.PlayerUiState
import com.slowcore.nativo.playback.SpeedChoice
import com.slowcore.studio.EffectState
import com.slowcore.studio.SleepTimerSnapshot
import com.slowcore.studio.bubble.BubbleHost
import com.slowcore.studio.bubble.WebHandoff
import kotlin.math.roundToInt

/**
 * N5.7a: a Bolha ligada ao Player do app novo. Ela tem a própria conexão com o [com.slowcore.nativo.playback.PlaybackService]
 * (a tela tem a dela), aberta na primeira vez que a Bolha pergunta algo; os toques viram os mesmos comandos dos botões
 * do Estúdio, e o retrato do efeito é o mesmo que a página do app antigo mandava ([effectStateOf]).
 */
object NativeBubbleHost : BubbleHost {
    private lateinit var app: Context
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var connection: PlayerConnection? = null

    private val effectListeners = mutableListOf<(EffectState) -> Unit>()
    private val playbackListeners = mutableListOf<() -> Unit>()
    private val sleepListeners = mutableListOf<(SleepTimerSnapshot) -> Unit>()
    private var last: PlayerUiState? = null

    fun install(context: Context) {
        app = context.applicationContext
        BubbleHost.install(this)
    }

    /** N5.7c: liga no tocador ao abrir o app, para saber se a música toca na hora de sair (só na linha principal). */
    fun connect() {
        player()
    }

    /** Só na linha principal: a conexão do Media3 pede isso. */
    private fun player(): PlayerConnection = connection ?: PlayerConnection(app).also {
        connection = it
        it.onChange = ::changed
    }

    private val state: PlayerUiState get() = if (Looper.myLooper() == Looper.getMainLooper()) player().state else last ?: PlayerUiState()

    private fun changed(next: PlayerUiState) {
        val before = last
        last = next
        if (before == null || effectStateOf(before) != effectStateOf(next)) {
            val effect = effectStateOf(next)
            effectListeners.toList().forEach { it(effect) }
        }
        if (before == null || before.isPlaying != next.isPlaying || before.hasSession != next.hasSession || before.title != next.title) {
            playbackListeners.toList().forEach { it() }
        }
        val sleep = sleepOf(next)
        if (before == null || sleepOf(before) != sleep) sleepListeners.toList().forEach { it(sleep) }
    }

    private fun onMain(action: PlayerConnection.() -> Unit): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) player().action() else main.post { player().action() }
        return true
    }

    override val effectState: EffectState get() = effectStateOf(state)
    override fun addEffectStateListener(listener: (EffectState) -> Unit) { effectListeners += listener; onMain { } }
    override fun removeEffectStateListener(listener: (EffectState) -> Unit) { effectListeners -= listener }

    override fun setPreset(presetId: String): Boolean {
        if (SpeedChoice.options.none { it.id == presetId }) return false
        return onMain { setSpeed(presetId) }
    }

    override fun toggleAmbience(ambienceId: String): Boolean {
        if (!AmbienceMix.isAmbience(ambienceId)) return false
        if (effectState.blockedReason(ambienceId) != null) return false
        return onMain { toggleAmbience(ambienceId) }
    }

    override val hasAppSession: Boolean get() = state.hasSession
    override val isAppPlaying: Boolean get() = state.isPlaying
    override val currentTrackTitle: String get() = state.title
    override fun addPlaybackStateListener(listener: () -> Unit) { playbackListeners += listener; onMain { } }
    override fun removePlaybackStateListener(listener: () -> Unit) { playbackListeners -= listener }

    override fun getSleepTimerState(): SleepTimerSnapshot = sleepOf(state)
    override fun addSleepTimerListener(listener: (SleepTimerSnapshot) -> Unit) { sleepListeners += listener; onMain { } }
    override fun removeSleepTimerListener(listener: (SleepTimerSnapshot) -> Unit) { sleepListeners -= listener }
    override fun startSleepTimerMinutes(minutes: Int): Boolean = minutes > 0 && onMain { sleepMinutes(minutes) }
    override fun startSleepTimerEndOfTrack(): Boolean = hasAppSession && onMain { sleepEndOfTrack() }
    override fun cancelSleepTimer(): Boolean = onMain { cancelSleep() }

    /** Fica para a N5.7d (aba Online). */
    override fun openWebHandoff(context: Context, handoff: WebHandoff, label: String) = Unit

    internal fun sleepOf(s: PlayerUiState) = SleepTimerSnapshot(
        mode = s.sleepMode,
        totalDurationMs = s.sleepTotalMs,
        endAtElapsedMs = s.sleepEndElapsedMs,
        fadeStarted = s.sleepFading,
        armedTrackTitle = if (s.sleepMode == com.slowcore.studio.SleepTimerMode.END_OF_TRACK) s.title else "",
    )

    /** O personalizado que não aceita ambiente (o mesmo texto da página do app antigo). */
    internal const val MIX_REQUIRES_SPEED_REASON = "Este personalizado não aceita ambiente. Escolha Normal ou uma velocidade."

    /** O retrato do efeito do Player como a página do app antigo montava (`buildEffectState` de `effectState.ts`). */
    internal fun effectStateOf(s: PlayerUiState): EffectState {
        val effect = s.effect
        val custom = effect.isCustom || effect.saved != null
        val enabled = !s.comparing && !effect.isOriginal
        val presetId = when {
            !enabled -> EffectState.DEFAULT_PRESET_ID
            custom -> "custom"
            else -> effect.speedId
        }
        val rate = s.rate ?: s.settings.speed
        val speed = if (!enabled || !rate.isFinite() || rate <= 0) 1f else ((rate * 100).roundToInt() / 100f)
        val ambiences = if (enabled) effect.ambiences else emptyList()
        val blocked = PresetCatalog.ambienceGroups.values.flatten().mapNotNull { id ->
            val reason = when {
                !effect.canMix -> MIX_REQUIRES_SPEED_REASON
                else -> AmbienceMix.chipStatus(ambiences, id).takeIf { it.disabled }?.reason
            }
            reason?.let { id to it }
        }.toMap()
        return EffectState(presetId, enabled, speed, ambiences, blocked, effectsLimited = false)
    }
}
