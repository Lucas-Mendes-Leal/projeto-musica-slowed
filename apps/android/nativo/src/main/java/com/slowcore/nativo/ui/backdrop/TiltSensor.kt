package com.slowcore.nativo.ui.backdrop

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.awaitCancellation

/**
 * O quanto o celular foi inclinado, de -1 a 1. O jeito de segurar vira o centro em alguns segundos: deitado na cama ou
 * na mesa, só o movimento conta. Sem sensor, fica em zero.
 */
internal class Tilt {
    var x = 0f
        private set
    var y = 0f
        private set

    /** O que o sensor diz agora para os lados, na mesma medida e sem descontar o jeito de segurar. */
    var pull = 0f
        private set

    /** Já houve leitura. */
    val felt: Boolean get() = !restX.isNaN()
    private var restX = Float.NaN
    private var restY = Float.NaN

    fun feel(gx: Float, gy: Float) {
        if (restX.isNaN()) {
            restX = gx
            restY = gy
        }
        pull = gx / FULL
        x = ((gx - restX) / FULL).coerceIn(-1f, 1f)
        y = ((gy - restY) / FULL).coerceIn(-1f, 1f)
        restX += (gx - restX) * SETTLE
        restY += (gy - restY) * SETTLE
    }

    private companion object {
        /** Uns 25 graus, em m/s². */
        const val FULL = 4f

        /** Por leitura (umas 15 por segundo): o centro anda até a posição nova em uns 5 segundos. */
        const val SETTLE = 0.015f
    }
}

/** Lê o sensor só com [active] e o app à vista; [quick] = umas 50 vezes por segundo, para o Mergulho. */
@Composable
internal fun rememberTilt(active: Boolean, quick: Boolean): Tilt {
    val tilt = remember { Tilt() }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(active, quick, lifecycle) {
        if (!active) return@LaunchedEffect
        val sensors = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return@LaunchedEffect
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val gx = event.values[0]
                val gy = event.values[1]
                // com o celular deitado, os eixos do sensor não giram junto com a tela
                when (ContextCompat.getDisplayOrDefault(context).rotation) {
                    Surface.ROTATION_90 -> tilt.feel(-gy, gx)
                    Surface.ROTATION_180 -> tilt.feel(-gx, -gy)
                    Surface.ROTATION_270 -> tilt.feel(gy, -gx)
                    else -> tilt.feel(gx, gy)
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            sensors.registerListener(listener, sensor, if (quick) SensorManager.SENSOR_DELAY_GAME else SensorManager.SENSOR_DELAY_UI)
            try {
                awaitCancellation()
            } finally {
                sensors.unregisterListener(listener)
            }
        }
    }
    return tilt
}
