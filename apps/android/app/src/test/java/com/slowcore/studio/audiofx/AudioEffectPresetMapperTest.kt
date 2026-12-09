package com.slowcore.studio.audiofx

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioEffectPresetMapperTest {

    private val catalog: List<NativePresetSettings> by lazy {
        val file = File("src/main/assets/${PresetCatalog.ASSET_NAME}")
        assertTrue(
            "Gere o catálogo com `npm run build:android-assets` antes dos testes",
            file.exists(),
        )
        PresetCatalog.parse(file.readText())
    }

    private fun preset(id: String): NativePresetSettings = catalog.first { it.id == id }

    private fun gainAt(plan: NativeEffectPlan, hz: Float): Float =
        plan.bandGainsDb[AudioEffectPresetMapper.BAND_CENTERS_HZ.indexOf(hz)]

    @Test
    fun catalogComesFromSharedPresetPackageWithAllOfficialPresets() {
        assertEquals(
            listOf(
                "normal", "slowed-reverb", "super-slowed", "ultra-slowed", "daycore",
                "nightcore", "sped-up", "lofi", "muffled", "underwater",
                "vintage-radio", "bass-boost", "8d-audio",
                "empty-mall", "concert-hall", "phonk-drive", "cassette", "rain", "storm",
            ),
            catalog.map { it.id },
        )
    }

    @Test
    fun normalAndDisabledSettingsAreFullBypass() {
        val normal = AudioEffectPresetMapper.map(preset("normal"))
        assertFalse(normal.active)
        assertTrue(normal.bandGainsDb.all { it == 0f })
        assertNull(normal.reverb)
        assertEquals(0f, normal.inputGainDb, 0f)
        assertEquals(0, normal.bassBoostStrength)
        assertTrue(normal.ignoredFeatures.isEmpty())

        val disabled = AudioEffectPresetMapper.map(preset("bass-boost").copy(enabled = false))
        assertFalse(disabled.active)
        assertTrue(disabled.bandGainsDb.all { it == 0f })
    }

    @Test
    fun everyOfficialPresetStaysWithinSafeAntiClippingLimits() {
        for (settings in catalog) {
            val plan = AudioEffectPresetMapper.map(settings)
            val label = settings.id
            assertEquals(label, AudioEffectPresetMapper.BAND_CENTERS_HZ.size, plan.bandGainsDb.size)
            assertTrue(label, plan.bandGainsDb.all { it in -24f..10f })
            assertTrue("$label sem folga de entrada", plan.inputGainDb <= 0f)
            assertEquals(label, -1f, plan.limiterThresholdDb, 0f)
            // Sem limiter (API 26–27) nenhuma banda pode reforçar acima de 0 dB
            assertTrue("$label fallback > 0 dB", plan.fallbackBandGainsDb.all { it <= 0.0001f })
            assertTrue(label, plan.bassBoostStrength in 0..1000)
            plan.reverb?.let { r ->
                assertTrue(label, r.roomLevelMb in -9000..0)
                assertTrue(label, r.roomHfLevelMb in -9000..0)
                assertTrue(label, r.decayTimeMs in 100..20000)
                assertTrue(label, r.decayHfRatioPermille in 100..2000)
                assertTrue(label, r.reflectionsLevelMb in -9000..1000)
                assertTrue(label, r.reverbLevelMb in -9000..2000)
                assertTrue(label, r.reverbDelayMs in 0..100)
                assertTrue(label, r.diffusionPermille in 0..1000)
                assertTrue(label, r.densityPermille in 0..1000)
                assertTrue(label, r.presetFallback in 1..6)
            }
            if (settings.id != "normal") assertTrue("$label deveria agir", plan.active)
        }
    }

    @Test
    fun bassBoostedReinforcesLowsAndLeavesHeadroom() {
        val plan = AudioEffectPresetMapper.map(preset("bass-boost"))
        assertEquals(7f, gainAt(plan, 31f), 0.01f)
        assertEquals(7f, gainAt(plan, 62f), 0.01f)
        assertTrue(gainAt(plan, 1000f) < 1f)
        assertEquals(-3.5f, plan.inputGainDb, 0.01f)
        assertFalse(plan.ignoresSpeed)
        assertTrue("saturação" in plan.ignoredFeatures)
        assertNull(plan.reverb)
    }

    @Test
    fun slowedReverbAppliesOnlyRoomAndEqAndFlagsSpeed() {
        val plan = AudioEffectPresetMapper.map(preset("slowed-reverb"))
        assertTrue(plan.ignoresSpeed)
        assertTrue("velocidade" in plan.ignoredFeatures)
        val reverb = assertNotNullReturn(plan.reverb)
        assertEquals(4.toShort(), reverb.presetFallback)
        assertEquals(-887, reverb.roomLevelMb)
        assertEquals(1800, reverb.decayTimeMs)
        // Low-pass 14 kHz suaviza só o topo
        assertTrue(gainAt(plan, 16000f) < -2f)
        assertTrue(gainAt(plan, 62f) > 2f)
    }

    @Test
    fun underwaterAndVintageRadioCutTheRightRegions() {
        val underwater = AudioEffectPresetMapper.map(preset("underwater"))
        assertEquals(-24f, gainAt(underwater, 16000f), 0f)
        assertTrue(gainAt(underwater, 4000f) < -20f)
        assertEquals(6.toShort(), assertNotNullReturn(underwater.reverb).presetFallback)

        val radio = AudioEffectPresetMapper.map(preset("vintage-radio"))
        assertEquals(-24f, gainAt(radio, 31f), 0f)
        assertTrue(gainAt(radio, 1000f) > 3f)
        assertTrue(gainAt(radio, 8000f) < -10f)
        assertNull(radio.reverb)
    }

    @Test
    fun interpolatesGainsForOtherDeviceBandLayouts() {
        val gains = AudioEffectPresetMapper.map(preset("bass-boost")).bandGainsDb
        assertEquals(gains[0], AudioEffectPresetMapper.interpolateGainDb(10f, gains), 0f)
        assertEquals(gains[5], AudioEffectPresetMapper.interpolateGainDb(1000f, gains), 0.0001f)
        assertEquals(gains.last(), AudioEffectPresetMapper.interpolateGainDb(20000f, gains), 0f)
        val between = AudioEffectPresetMapper.interpolateGainDb(177f, gains)
        assertTrue(between <= gains[2] && between >= gains[3])

        val cutoffs = AudioEffectPresetMapper.bandCutoffsHz()
        assertEquals(10, cutoffs.size)
        assertTrue(cutoffs.zipWithNext().all { (a, b) -> a < b })
        assertEquals(20000f, cutoffs.last(), 0f)
    }

    @Test
    fun wetAndBassConversionsRespectAndroidRanges() {
        assertEquals(-9000, AudioEffectPresetMapper.wetToMillibels(0f))
        assertEquals(0, AudioEffectPresetMapper.wetToMillibels(1f))
        assertEquals(-194, AudioEffectPresetMapper.wetToMillibels(0.8f))
        assertNull(AudioEffectPresetMapper.reverbPlan("none", 0.5f))
        assertNull(AudioEffectPresetMapper.reverbPlan("hall", 0f))
        assertEquals(0, AudioEffectPresetMapper.bassBoostStrength(-5.5f))
        assertEquals(700, AudioEffectPresetMapper.bassBoostStrength(7f))
        assertEquals(1000, AudioEffectPresetMapper.bassBoostStrength(15f))
    }

    private fun <T> assertNotNullReturn(value: T?): T {
        assertNotNull(value)
        return value!!
    }
}
