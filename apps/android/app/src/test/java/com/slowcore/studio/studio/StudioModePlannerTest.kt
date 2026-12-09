package com.slowcore.studio.studio

import com.slowcore.studio.audiofx.PresetCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class StudioModePlannerTest {
    private val catalog = PresetCatalog.parse(File("src/main/assets/${PresetCatalog.ASSET_NAME}").readText())

    @Test
    fun `chips de tom vem do catalogo oficial`() {
        val chips = StudioModePlanner.pitchChips(catalog)
        assertEquals(listOf("slowed-reverb", "normal", "nightcore"), chips.map { it.presetId })
        assertEquals(listOf("Slowed\n−2,8", "Normal\n0", "Nightcore\n+4,3"), chips.map { it.label })
        assertEquals(-2.81f, chips[0].semitones, 0.01f)
        assertEquals(0f, chips[1].semitones, 0f)
        assertEquals(4.27f, chips[2].semitones, 0.01f)
    }

    @Test
    fun `formato dos semitons em portugues`() {
        assertEquals("+4,3", StudioModePlanner.formatSemitones(4.274f))
        assertEquals("−2,8", StudioModePlanner.formatSemitones(-2.81f))
        assertEquals("0", StudioModePlanner.formatSemitones(0.01f))
    }

    @Test
    fun `so liga com a sessao do app e respeita quem bloqueia a copia`() {
        assertEquals(StudioModePlanner.Availability.OK, StudioModePlanner.availability(1849, "com.google.android.apps.youtube.music"))
        // sessão 0 = mix global: silenciaria o próprio SlowCore
        assertEquals(StudioModePlanner.Availability.NO_SESSION, StudioModePlanner.availability(0, "com.google.android.youtube"))
        assertEquals(StudioModePlanner.Availability.NO_SESSION, StudioModePlanner.availability(null, null))
        assertEquals(StudioModePlanner.Availability.BLOCKED_APP, StudioModePlanner.availability(77, "com.spotify.music"))
        assertEquals("Spotify", StudioModePlanner.blockedAppName("com.spotify.music"))
        assertNull(StudioModePlanner.blockedAppName("com.google.android.apps.youtube.music"))
    }

    @Test
    fun `desiste quando so chega silencio desde o inicio`() {
        val watchdog = SilenceWatchdog(sampleRate = 48_000, limitMs = 1_000)
        repeat(49) { assertFalse(watchdog.onBlock(960, silent = true)) } // 0,98 s
        assertTrue(watchdog.onBlock(960, silent = true)) // 1,0 s
    }

    @Test
    fun `pausa depois de tocar nao desliga`() {
        val watchdog = SilenceWatchdog(sampleRate = 48_000, limitMs = 1_000)
        assertFalse(watchdog.onBlock(960, silent = false))
        assertTrue(watchdog.heardSound)
        repeat(500) { assertFalse(watchdog.onBlock(960, silent = true)) }
    }

    @Test
    fun `bloco mudo`() {
        assertTrue(SilenceWatchdog.isSilent(shortArrayOf(0, 2, -2), 3))
        assertFalse(SilenceWatchdog.isSilent(shortArrayOf(0, 3), 2))
    }

    @Test
    fun `tom segue a velocidade do app pela formula do disco`() {
        // YouTube a 0,75× mantém o tom; descer 4,98 semitons vira o Slowed real
        assertEquals(-4.98f, StudioModePlanner.semitonesForAppSpeed(0.75f)!!, 0.01f)
        assertEquals(3.86f, StudioModePlanner.semitonesForAppSpeed(1.25f)!!, 0.01f)
        assertEquals(0f, StudioModePlanner.semitonesForAppSpeed(1.0f)!!, 0f)
        assertEquals(0f, StudioModePlanner.semitonesForAppSpeed(1.004f)!!, 0f)
        // fora da faixa do YouTube: limita a 0,25×–2×
        assertEquals(-12f, StudioModePlanner.semitonesForAppSpeed(0.1f)!!, 0.01f)
        assertEquals(12f, StudioModePlanner.semitonesForAppSpeed(3f)!!, 0.01f)
        assertNull(StudioModePlanner.semitonesForAppSpeed(null))
        assertNull(StudioModePlanner.semitonesForAppSpeed(0f))
        assertNull(StudioModePlanner.semitonesForAppSpeed(Float.NaN))
    }

    @Test
    fun `velocidade so vale tocando e dentro da faixa`() {
        assertEquals(0.75f, StudioModePlanner.usableAppSpeed(isPlaying = true, reported = 0.75f)!!, 0f)
        assertNull(StudioModePlanner.usableAppSpeed(isPlaying = false, reported = 0.75f))
        assertNull(StudioModePlanner.usableAppSpeed(isPlaying = true, reported = 0f))
        assertNull(StudioModePlanner.usableAppSpeed(isPlaying = true, reported = Float.POSITIVE_INFINITY))
        assertEquals("0,75×", StudioModePlanner.formatSpeed(0.75f))
        assertEquals("1,25×", StudioModePlanner.formatSpeed(1.25f))
    }

    @Test
    fun `pouco atraso so em app de video`() {
        assertTrue(StudioModePlanner.prefersLowLatency("com.google.android.youtube"))
        assertFalse(StudioModePlanner.prefersLowLatency("com.google.android.apps.youtube.music"))
        assertFalse(StudioModePlanner.prefersLowLatency(null))
    }

    @Test
    fun `anti-chiado do Nightcore vem do catalogo e so liga com tom subindo`() {
        val hz = StudioModePlanner.antiHissHz(catalog)
        assertEquals(16_000f, hz, 0f)
        assertEquals(16_000f, StudioModePlanner.lowPassForPitch(4.27f, hz), 0f)
        assertEquals(0f, StudioModePlanner.lowPassForPitch(0f, hz), 0f)
        assertEquals(0f, StudioModePlanner.lowPassForPitch(-2.81f, hz), 0f)
    }
}
