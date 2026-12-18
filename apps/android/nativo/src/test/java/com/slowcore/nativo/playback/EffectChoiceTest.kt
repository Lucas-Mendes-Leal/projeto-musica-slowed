package com.slowcore.nativo.playback

import com.slowcore.core.presets.AmbienceMix
import com.slowcore.core.presets.PresetCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectChoiceTest {
    private val slowed = EffectChoice("slowed-reverb")

    @Test
    fun ambiencesMixOnlyWithASpeedPreset() {
        val normal = EffectChoice()
        assertNull(normal.toggle("rain"))
        val chip = normal.chip("rain")
        assertTrue(chip.disabled)
        assertEquals(EffectChoice.NEEDS_SPEED_REASON, chip.reason)
        assertFalse(normal.engine.effectsOn) // Normal: som original
    }

    @Test
    fun theEngineGetsTheCatalogMix() {
        val mixed = slowed.toggle("rain")!!.toggle("cassette")!!
        assertEquals(listOf("cassette", "rain"), mixed.ambiences) // ordem fixa dos grupos
        val expected = SpeedChoice.engineFor(AmbienceMix.combine("slowed-reverb", "cassette", "rain"))
        assertEquals(expected, mixed.engine)
        val e = mixed.engine
        assertTrue(e.effectsOn)
        assertEquals(PresetCatalog.byId("rain")!!.settings.rainLevel, e.rainLevel, 0.0)
        assertEquals(PresetCatalog.byId("cassette")!!.settings.wowFlutter, e.wowFlutter, 0.0)
        assertEquals(PresetCatalog.byId("slowed-reverb")!!.settings.speed.toFloat(), e.speed)
        // 8D chega pelo ambiente de lugar
        assertTrue(slowed.toggle("8d-audio")!!.engine.pan8d)
        // sem ambiente, o preset como antes
        assertEquals(SpeedChoice.byId("slowed-reverb").engine, slowed.engine)
    }

    @Test
    fun tapsFollowTheCatalogRules() {
        val rain = slowed.toggle("rain")!!
        assertEquals(listOf("storm"), rain.toggle("storm")!!.ambiences) // mesmo grupo troca
        assertEquals(emptyList<String>(), rain.toggle("rain")!!.ambiences) // ativo desmarca
        assertNull(rain.toggle("underwater")) // não combina
        assertTrue(rain.chip("underwater").reason!!.startsWith("Não combina"))
        val two = rain.toggle("lofi")!!
        assertNull(two.toggle("bass-boost")) // máximo de 2
        assertEquals(AmbienceMix.MAX_AMBIENCES_REASON, two.chip("bass-boost").reason)
        assertNull(slowed.toggle("nightcore")) // velocidade não é ambiente
    }

    @Test
    fun changingSpeedKeepsAmbiencesAndNormalDropsThem() {
        val mixed = slowed.toggle("rain")!!
        assertEquals(EffectChoice("nightcore", listOf("rain")), mixed.withSpeed("nightcore"))
        assertEquals(EffectChoice(), mixed.withSpeed("normal"))
        assertEquals(EffectChoice(), mixed.withSpeed("???"))
    }

    @Test
    fun savedChoicesAreCleanedUp() {
        assertEquals(EffectChoice("slowed-reverb", listOf("cassette", "rain")), EffectChoice.of("slowed-reverb", listOf("rain", "cassette")))
        assertEquals(EffectChoice(), EffectChoice.of("normal", listOf("rain")))
        assertEquals(EffectChoice(), EffectChoice.of("lofi", listOf("rain"))) // ambiente não é velocidade
        assertEquals(EffectChoice("nightcore", listOf("underwater")), EffectChoice.of("nightcore", listOf("underwater", "rain"))) // par que não combina
        assertEquals(EffectChoice("nightcore", listOf("rain")), EffectChoice.of("nightcore", listOf("???", "rain", "rain")))
        assertEquals(EffectChoice("nightcore"), EffectChoice.of("nightcore", null))
    }

    @Test
    fun labelsAndChipOrder() {
        assertEquals("Velocidade 0,85x", slowed.label)
        assertEquals("0,85x + " + PresetCatalog.byId("rain")!!.shortLabel, slowed.toggle("rain")!!.label)
        assertEquals(PresetCatalog.ambiencePresetIds.toSet(), EffectChoice.ambienceIds.toSet())
        assertEquals("timbre", AmbienceMix.groupOf(EffectChoice.ambienceIds.first()))
        assertEquals("rain", AmbienceMix.groupOf(EffectChoice.ambienceIds.last()))
    }
}
