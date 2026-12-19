package com.slowcore.nativo.playback

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** N5.1c: a conta do toque contra a do app antigo (`waveformReference.test.ts` gera os casos). */
class WaveformTouchTest {
    @Test
    fun touchEqualsTheOldApp() {
        val touches = JSONObject(File("../../../packages/audio-reference/reference/waveform.json").readText()).getJSONArray("touches")
        for (i in 0 until touches.length()) {
            val t = touches.getJSONArray(i)
            val x = t.getDouble(0).toFloat()
            val width = t.getDouble(1).toFloat()
            assertEquals("x $x em $width", t.getDouble(2), WaveformTouch.ratio(x, width).toDouble(), 1e-6)
        }
        assertEquals(112, touches.length())
    }

    @Test
    fun barsPlayedAndHeight() {
        assertEquals(0, WaveformTouch.played(0f, 120))
        assertEquals(60, WaveformTouch.played(0.5f, 120))
        assertEquals(120, WaveformTouch.played(1f, 120))
        assertEquals(0.12f, WaveformTouch.height(0), 0f)
        assertEquals(0.46f, WaveformTouch.height(455), 0f)
        assertEquals(1f, WaveformTouch.height(1000), 0f)
    }
}
