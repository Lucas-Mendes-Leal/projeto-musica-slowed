package com.slowcore.nativo.playback

import com.slowcore.core.presets.PresetCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedChoiceTest {
    @Test
    fun optionsComeFromTheCatalogSpeedPresets() {
        // Normal primeiro (como na tela do app antigo), depois os presets de velocidade do catálogo
        assertEquals(listOf("normal") + PresetCatalog.speedPresetIds, SpeedChoice.options.map { it.id })
        val normal = SpeedChoice.byId("normal")
        assertEquals(1.0, normal.rate, 0.0)
        val slowed = SpeedChoice.byId("slowed-reverb")
        assertEquals(PresetCatalog.byId("slowed-reverb")!!.settings.speed.toFloat(), slowed.speed)
        assertEquals((PresetCatalog.byId("slowed-reverb")!!.settings.pitchSemitones * 100).toFloat(), slowed.detuneCents)
        // cada opção fica dentro dos limites do catálogo
        val limit = PresetCatalog.limit("speed")
        assertTrue(SpeedChoice.options.all { it.speed >= limit.min && it.speed <= limit.max })
    }

    @Test
    fun presetsBringTheirFiltersAndNormalHasNone() {
        assertFalse(SpeedChoice.byId("normal").engine.effectsOn)
        for (option in SpeedChoice.options.filter { it.id != "normal" }) {
            val s = PresetCatalog.byId(option.id)!!.settings
            val e = option.engine
            assertTrue(option.id, e.effectsOn)
            assertEquals(option.id, s.highPassHz.toFloat(), e.highPassHz)
            assertEquals(option.id, s.lowPassHz.toFloat(), e.lowPassHz)
            assertEquals(option.id, s.bassBoostDb.toFloat(), e.bassBoostDb)
            assertEquals(option.id, s.midGainDb.toFloat(), e.midGainDb)
            assertEquals(option.id, s.trebleGainDb.toFloat(), e.trebleGainDb)
            assertEquals(option.id, s.saturation, e.saturation, 0.0)
            assertEquals(option.id, s.reverbRoom, e.reverbRoom)
            assertEquals(option.id, s.reverbWet, e.reverbWet, 0.0)
            assertEquals(option.id, s.pan8dEnabled, e.pan8d)
            assertEquals(option.id, s.pan8dRateHz, e.pan8dRateHz, 0.0)
            assertEquals(option.id, s.wowFlutter, e.wowFlutter, 0.0)
            assertEquals(option.id, s.tapeHiss, e.tapeHiss, 0.0)
            assertEquals(option.id, s.rainLevel, e.rainLevel, 0.0)
            assertEquals(option.id, s.stormLevel, e.stormLevel, 0.0)
        }
        // o Nightcore traz o corte anti-chiado (passa-baixa abaixo de 20 kHz)
        assertTrue(SpeedChoice.byId("nightcore").engine.lowPassHz < 20000f)
    }

    @Test
    fun unknownIdIsNormal() {
        assertEquals("normal", SpeedChoice.byId(null).id)
        assertEquals("normal", SpeedChoice.byId("rain").id) // ambiente não é velocidade
        assertEquals("normal", SpeedChoice.byId("???").id)
    }

    @Test
    fun rateLabel() {
        assertEquals("1x", SpeedChoice.rateLabel(1.0))
        assertEquals("0,85x", SpeedChoice.rateLabel(0.85f.toDouble()))
        assertEquals("1,28x", SpeedChoice.rateLabel(1.28))
        assertEquals("1,5x", SpeedChoice.rateLabel(1.5))
    }
}
