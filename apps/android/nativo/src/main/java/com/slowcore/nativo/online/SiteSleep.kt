package com.slowcore.nativo.online

import com.slowcore.nativo.bubble.NativeBubbleHost
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.slowcore.studio.MediaCommandScript
import com.slowcore.studio.MediaControlBridge
import com.slowcore.studio.SleepTimerLogic
import com.slowcore.studio.SleepTimerMode
import com.slowcore.studio.SleepTimerSnapshot
import com.slowcore.studio.SleepTimerTickAction

/**
 * N5.6e: o timer de sono do painel do site, com a mesma regra do app antigo (`SleepTimerLogic`): no fim do tempo a
 * página abaixa o som em até 20 s e pausa; "fim da música" para quando ela acaba ou troca. O do Player é outro, no
 * `PlaybackService`: cada um para o que ele toca.
 */
internal object SiteSleep {
    private val main = Handler(Looper.getMainLooper())

    @Volatile var state = SleepTimerSnapshot.OFF
        private set

    fun json(): String = state.toJson(SystemClock.elapsedRealtime())

    fun startMinutes(minutes: Int): Boolean {
        val next = SleepTimerLogic.startMinutes(minutes, SystemClock.elapsedRealtime()) ?: return false
        replace(next)
        return true
    }

    fun startEndOfTrack(): Boolean {
        replace(SleepTimerLogic.startEndOfTrack(OnlineWeb.title))
        return true
    }

    fun cancel(): Boolean {
        replace(SleepTimerSnapshot.OFF)
        return true
    }

    /** A página avisa que a música acabou. */
    fun trackEnded(): Boolean {
        val (next, stop) = SleepTimerLogic.evaluateTrackEnded(state)
        if (!stop) return false
        state = next
        main.post { stop() }
        return true
    }

    /** No YouTube a próxima começa sozinha: trocar de música também vale como fim (linha da tela). */
    fun titleChanged(title: String) {
        val (next, stop) = SleepTimerLogic.evaluateTrackTitleChanged(state, title)
        state = next
        if (stop) stop()
    }

    private fun replace(next: SleepTimerSnapshot) {
        val wasFading = state.fadeStarted
        state = next
        holdUntilMs = 0L
        main.post {
            if (wasFading) OnlineWeb.command(MediaControlBridge.COMMAND_SLEEP_CANCEL)
            main.removeCallbacks(tick)
            if (next.mode == SleepTimerMode.DURATION) main.post(tick)
            changed()
        }
    }

    /** Até quando a próxima música, que o site começa sozinho, também é pausada (uma vez). */
    @Volatile private var holdUntilMs = 0L

    private fun stop() {
        holdUntilMs = SystemClock.elapsedRealtime() + HOLD_MS
        OnlineWeb.command(MediaCommandScript.sleepStopCommand(0))
        changed()
    }

    /** O site voltou a tocar: logo depois do fim do timer, é o YouTube Music emendando a próxima. */
    fun onPlaying() {
        if (holdUntilMs == 0L) return
        val hold = SystemClock.elapsedRealtime() < holdUntilMs
        holdUntilMs = 0L
        if (hold) OnlineWeb.command(MediaControlBridge.COMMAND_PAUSE)
    }

    private const val HOLD_MS = 10_000L

    private val tick = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            val (next, action) = SleepTimerLogic.evaluateTick(state, now)
            state = next
            when (action) {
                SleepTimerTickAction.START_FADE -> {
                    OnlineWeb.command(MediaCommandScript.sleepStopCommand(SleepTimerLogic.fadeSecondsFor(next.remainingMs(now))))
                    changed()
                }
                SleepTimerTickAction.FINISH_PAUSE -> {
                    OnlineWeb.command(MediaControlBridge.COMMAND_PAUSE)
                    changed()
                }
                SleepTimerTickAction.NONE -> Unit
            }
            if (state.mode == SleepTimerMode.DURATION) main.postDelayed(this, sleepTickDelay(state, now))
        }
    }

    private fun changed() {
        OnlineWeb.runScript("window.__SLOWCORE_SLEEP_TIMER_UPDATED__?.()")
        NativeBubbleHost.siteChanged()
    }
}

/** Longe do fim, o timer acorda pouco (no máximo a cada minuto); perto da hora de abaixar o som, a cada segundo. */
internal fun sleepTickDelay(state: SleepTimerSnapshot, now: Long): Long {
    if (state.fadeStarted) return 1_000L
    return (state.remainingMs(now) - SleepTimerLogic.FADE_DURATION_MS).coerceIn(1_000L, 60_000L)
}

private val SITE_NAMES = setOf("youtube", "youtube music", "soundcloud", "bandcamp")

/** Só o nome do site (aparece um instante ao pular ou carregar) não é o nome de uma música. */
internal fun isSongTitle(title: String): Boolean = title.isNotBlank() && title.trim().lowercase() !in SITE_NAMES
