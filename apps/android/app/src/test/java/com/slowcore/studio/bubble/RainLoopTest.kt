package com.slowcore.studio.bubble

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RainLoopTest {

    private val rain = RainLoop.loopById("rain")!!
    private val storm = RainLoop.loopById("storm")!!

    @Test
    fun loopsMatchTheAppFilesAndLoudness() {
        // Mesmos arquivos e volumes medidos que o app usa (fonte: rainTextures.ts)
        val source = File("../../extension/src/audio/rainTextures.ts").readText()
        RainLoop.LOOPS.forEach { loop ->
            val pattern = Regex("""${loop.presetId}: \{ path: '([^']+)', lufs: (-?\d+(?:\.\d+)?) \}""")
            val match = pattern.find(source) ?: error("rainTextures.ts sem ${loop.presetId}")
            assertEquals(match.groupValues[1], loop.assetPath)
            assertEquals(match.groupValues[2].toFloat(), loop.lufs, 0f)
            assertTrue("loop no APK: ${loop.assetPath}", File("src/main/assets/${loop.assetPath}").isFile)
        }
    }

    @Test
    fun gainSitsBelowTheMusicWithASafeCeiling() {
        // nível 0,5 → 14 LU abaixo de −14 LUFS = −28 LUFS
        assertEquals(0.398f, RainLoop.gain(rain, 0.5f), 0.001f) // −8 dB
        assertEquals(0.631f, RainLoop.gain(storm, 0.5f), 0.001f) // −4 dB
        // cada dobro soma 6 dB
        assertEquals(0.796f, RainLoop.gain(rain, 1f), 0.001f)
        assertEquals(0.199f, RainLoop.gain(rain, 0.25f), 0.001f)
        // teto: a tempestade no máximo fica no volume do arquivo
        assertEquals(1f, RainLoop.gain(storm, 1f), 0f)
        assertEquals(0f, RainLoop.gain(rain, 0f), 0f)
        assertEquals(0f, RainLoop.gain(rain, Float.NaN), 0f)
    }

    @Test
    fun rainPlaysOnlyWithMusicFromAnotherApp() {
        assertEquals(rain, RainLoop.loopFor(listOf("bass-boost", "rain")))
        assertNull(RainLoop.loopFor(listOf("lofi")))
        assertTrue(RainLoop.shouldPlay(rain, enabled = true, level = 0.5f, otherMediaPlaying = true))
        assertFalse(RainLoop.shouldPlay(rain, enabled = false, level = 0.5f, otherMediaPlaying = true))
        assertFalse(RainLoop.shouldPlay(rain, enabled = true, level = 0f, otherMediaPlaying = true))
        assertFalse(RainLoop.shouldPlay(rain, enabled = true, level = 0.5f, otherMediaPlaying = false))
        assertFalse(RainLoop.shouldPlay(null, enabled = true, level = 0.5f, otherMediaPlaying = true))

        assertTrue(RainLoop.otherMediaPlaying(1, slowCoreAppPlaying = false))
        assertFalse(RainLoop.otherMediaPlaying(0, slowCoreAppPlaying = false))
        assertFalse(RainLoop.otherMediaPlaying(1, slowCoreAppPlaying = true))
    }
}
