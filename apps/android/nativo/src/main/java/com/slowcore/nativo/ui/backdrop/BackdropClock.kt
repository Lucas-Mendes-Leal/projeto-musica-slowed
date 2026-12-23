package com.slowcore.nativo.ui.backdrop

import android.animation.ValueAnimator
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.abs
import kotlin.math.roundToInt

/** N7.2a: o passo dos fundos animados. */
internal object BackdropPace {
    /** O gasto cresce com os quadros por segundo (medição da 17.2); os fundos andam devagar e 30 bastam: um quadro a cada 3 numa tela de 90 Hz. */
    const val CALM_MS = 30f

    /** Depois de um engasgo, a animação não pula para a frente. */
    const val MAX_STEP_S = 0.1f

    fun step(beforeNanos: Long, nowNanos: Long): Float = ((nowNanos - beforeNanos) / 1e9f).coerceIn(0f, MAX_STEP_S)

    /** Um corpo que anda, luta ou dança pede mais: 60 por segundo, ou 45 (um quadro sim, outro não) numa tela de 90 Hz. */
    const val BODY_MS = 14f

    /** Numa tela de 90 Hz, 60 quadros por segundo não cabem certinho: só 45. As de 60 e de 120 servem como estão. */
    fun fits60(hz: Float): Boolean = (hz / 60).let { abs(it - it.roundToInt()) < 0.05f && it > 0.9f }

    /** Já passou tempo bastante desde o último passo? Os quadros da tela chegam com uma folga pequena. */
    fun due(sinceNanos: Long, gapMs: Float): Boolean = sinceNanos >= gapMs * 1e6f
}

/** N7.6: com [on], pede a tela em 60 Hz quando ela oferece um ritmo em que 60 quadros não cabem; depois devolve a escolha ao Android. */
@Composable
internal fun SteadyScreen(on: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    DisposableEffect(on, window) {
        val rates = view.display?.supportedModes?.map { it.refreshRate }.orEmpty()
        val asks = on && rates.any { !BackdropPace.fits60(it) } && rates.any { abs(it - 60) < 1 }
        fun prefer(hz: Float) {
            window.attributes = window.attributes.apply { preferredRefreshRate = hz }
        }
        if (asks) prefer(60f)
        onDispose { if (asks) prefer(0f) }
    }
}

/**
 * Os segundos de animação, lidos só na hora de desenhar (a tela não é remontada a cada quadro). Andam com [running] e o
 * app à vista; parados, guardam o ponto. "Remover animações" e a economia de bateria do Android também param.
 */
@Composable
internal fun rememberBackdropTime(running: Boolean, gapMs: Float = BackdropPace.CALM_MS, onStep: (Float) -> Unit): FloatState {
    val step by rememberUpdatedState(onStep)
    val time = rememberSaveable { mutableFloatStateOf(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(running, lifecycle, gapMs) {
        if (!running) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (!ValueAnimator.areAnimatorsEnabled()) return@repeatOnLifecycle // conferido de novo ao voltar para o app
            var last = withFrameNanos { it }
            while (true) {
                // no compasso da tela: com uma espera solta, os quadros saíam em intervalos tortos e a cena tremia
                withFrameNanos { now ->
                    if (BackdropPace.due(now - last, gapMs)) {
                        val seconds = BackdropPace.step(last, now)
                        last = now
                        step(seconds)
                        time.floatValue += seconds
                    }
                }
            }
        }
    }
    return time
}
