package com.slowcore.nativo.ui.backdrop

import android.animation.ValueAnimator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

/** N7.2a: o passo dos fundos animados. */
internal object BackdropPace {
    /** O gasto cresce com os quadros por segundo (medição da 17.2); os fundos andam devagar e 30 bastam. */
    const val FPS = 30
    const val FRAME_MS = 1000L / FPS

    /** Depois de um engasgo, a animação não pula para a frente. */
    const val MAX_STEP_S = 0.1f

    fun step(beforeNanos: Long, nowNanos: Long): Float = ((nowNanos - beforeNanos) / 1e9f).coerceIn(0f, MAX_STEP_S)

    fun wait(spentMs: Long): Long = (FRAME_MS - spentMs).coerceAtLeast(1)
}

/**
 * Os segundos de animação, lidos só na hora de desenhar (a tela não é remontada a cada quadro). Andam com [running] e o
 * app à vista; parados, guardam o ponto. "Remover animações" e a economia de bateria do Android também param.
 */
@Composable
internal fun rememberBackdropTime(running: Boolean, onStep: (Float) -> Unit): FloatState {
    val step by rememberUpdatedState(onStep)
    val time = rememberSaveable { mutableFloatStateOf(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(running, lifecycle) {
        if (!running) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (!ValueAnimator.areAnimatorsEnabled()) return@repeatOnLifecycle // conferido de novo ao voltar para o app
            var last = System.nanoTime()
            while (true) {
                // sem pedir um quadro à tela para acertar a hora: cada passo desenhava duas vezes
                delay(BackdropPace.wait((System.nanoTime() - last) / 1_000_000))
                val now = System.nanoTime()
                val seconds = BackdropPace.step(last, now)
                last = now
                step(seconds)
                time.floatValue += seconds
            }
        }
    }
    return time
}
