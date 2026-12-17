package com.slowcore.nativo.playback

import com.slowcore.core.presets.PresetCatalog
import org.junit.Assert.assertEquals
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
