package com.slowcore.nativo.bubble

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.slowcore.core.presets.AmbienceMix
import com.slowcore.core.presets.PresetCatalog
import com.slowcore.nativo.online.BubbleHandoff
import com.slowcore.nativo.online.OnlineWeb
import com.slowcore.nativo.online.SiteSleep
import com.slowcore.nativo.playback.PlayerConnection
import com.slowcore.nativo.playback.PlayerUiState
import com.slowcore.nativo.playback.SpeedChoice
import com.slowcore.studio.EffectState
import com.slowcore.studio.MediaCommandScript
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

    /**
     * N5.7d: o site da aba Online tocou depois do Player e a página continua aberta: a Bolha fala com ele (o efeito que a
     * página contou, os comandos dela e o timer do site), como o app antigo, em que tudo passava pela página.
     */
    private val siteActive: Boolean get() = OnlineWeb.siteIsLast && OnlineWeb.hasPage

    // o que a Bolha viu por último: só avisa o que mudou
    private var seenEffect: EffectState? = null
    private var seenPlayback: List<Any>? = null
    private var seenSleep: SleepTimerSnapshot? = null

    private fun changed(next: PlayerUiState) {
        last = next
        publish()
    }

    /** N5.7d: o site tocou, pausou, trocou de música, de efeito ou de timer (qualquer linha). */
    fun siteChanged() {
        main.post(::publish)
    }

    private fun publish() {
        val effect = effectState
        if (effect != seenEffect) {
            seenEffect = effect
            effectListeners.toList().forEach { it(effect) }
        }
        val playback = listOf(isAppPlaying, hasAppSession, currentTrackTitle)
        if (playback != seenPlayback) {
            seenPlayback = playback
            playbackListeners.toList().forEach { it() }
        }
        val sleep = getSleepTimerState()
        if (sleep != seenSleep) {
            seenSleep = sleep
            sleepListeners.toList().forEach { it(sleep) }
        }
    }

    private fun onMain(action: PlayerConnection.() -> Unit): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) player().action() else main.post { player().action() }
        return true
    }

    /** Um comando conhecido para a página ([MediaCommandScript]); a WebView só roda na linha da tela. */
    private fun site(command: String?): Boolean {
        if (command == null) return false
        main.post { OnlineWeb.command(command) }
        return true
    }

    override val effectState: EffectState get() = if (siteActive) OnlineWeb.effect else effectStateOf(state)
    override fun addEffectStateListener(listener: (EffectState) -> Unit) { effectListeners += listener; onMain { } }
    override fun removeEffectStateListener(listener: (EffectState) -> Unit) { effectListeners -= listener }

    override fun setPreset(presetId: String): Boolean {
        if (siteActive) return site(MediaCommandScript.setPresetCommand(presetId))
        if (SpeedChoice.options.none { it.id == presetId }) return false
        return onMain { setSpeed(presetId) }
    }

    override fun toggleAmbience(ambienceId: String): Boolean {
        if (siteActive) return site(MediaCommandScript.toggleAmbienceCommand(ambienceId))
        if (!AmbienceMix.isAmbience(ambienceId)) return false
        if (effectState.blockedReason(ambienceId) != null) return false
        return onMain { toggleAmbience(ambienceId) }
    }

    override val hasAppSession: Boolean get() = siteActive || state.hasSession
    override val isAppPlaying: Boolean get() = state.isPlaying || OnlineWeb.isPlaying
    override val currentTrackTitle: String get() = if (siteActive) OnlineWeb.title else state.title
    override fun addPlaybackStateListener(listener: () -> Unit) { playbackListeners += listener; onMain { } }
    override fun removePlaybackStateListener(listener: () -> Unit) { playbackListeners -= listener }

    override fun getSleepTimerState(): SleepTimerSnapshot = if (siteActive) SiteSleep.state else sleepOf(state)
    override fun addSleepTimerListener(listener: (SleepTimerSnapshot) -> Unit) { sleepListeners += listener; onMain { } }
    override fun removeSleepTimerListener(listener: (SleepTimerSnapshot) -> Unit) { sleepListeners -= listener }
    override fun startSleepTimerMinutes(minutes: Int): Boolean = when {
        minutes <= 0 -> false
        siteActive -> SiteSleep.startMinutes(minutes).also { siteChanged() }
        else -> onMain { sleepMinutes(minutes) }
    }
    override fun startSleepTimerEndOfTrack(): Boolean = when {
        siteActive -> SiteSleep.startEndOfTrack().also { siteChanged() }
        else -> hasAppSession && onMain { sleepEndOfTrack() }
    }
    override fun cancelSleepTimer(): Boolean = if (siteActive) SiteSleep.cancel().also { siteChanged() } else onMain { cancelSleep() }

    /** N5.7d: "Ouvir no SlowCore" com outro app tocando: a aba Online abre com o efeito (como o app antigo). */
    override fun openWebHandoff(context: Context, handoff: WebHandoff, label: String) {
        context.startActivity(BubbleHandoff.intent(context, handoff, label))
    }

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
