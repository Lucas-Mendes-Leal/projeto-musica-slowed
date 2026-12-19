package com.slowcore.nativo.playback

import com.slowcore.core.audio.TrackRhythm
import com.slowcore.core.presets.AmbienceMix
import com.slowcore.core.presets.AutoBpm
import com.slowcore.core.presets.PresetCatalog
import com.slowcore.nativo.export.ExportJob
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

    @Test
    fun automaticFollowsEachSong() {
        val auto = slowed.copy(auto = true)
        val timbre = AutoBpm.SpectralProfile(48.9, 25.3, 1.81, 3233.0)
        val rec = AutoBpm.compute("slowed-reverb", 150, timbre)
        assertEquals(SpeedChoice.engineFor(rec.settings), auto.engineFor(150, timbre))
        assertTrue("músicas rápidas e lentas com velocidades diferentes", auto.engineFor(170, null).speed < auto.engineFor(70, null).speed)
        // com ambientes: a velocidade continua a do ritmo e a mistura vai por cima
        val rain = auto.toggle("rain")!!
        assertTrue(rain.auto)
        assertEquals(SpeedChoice.engineFor(AmbienceMix.mixInto(rec.settings, "rain")), rain.engineFor(150, timbre))
        assertEquals(rec.settings.speed.toFloat(), rain.engineFor(150, timbre).speed)
        // sem ritmo, desligado ou no Normal: o preset como é
        assertEquals(slowed.engine, auto.engineFor(null, null))
        assertEquals(slowed.engine, slowed.engineFor(150, timbre))
        val normal = auto.withSpeed("normal")
        assertEquals(EffectChoice(auto = true), normal)
        assertFalse(normal.autoActive)
        assertFalse(normal.engineFor(150, timbre).effectsOn)
        assertNull(normal.recommendation(150, timbre))
        assertEquals("Auto 0,82x", auto.label(0.82))
        assertEquals("Auto 0,82x + Chuva", rain.label(0.82))
        assertEquals("Velocidade 1x", normal.label(1.0))
    }

    @Test
    fun screenSaysWhatTheAutomaticIsDoing() {
        val on = PlayerUiState(auto = true, speedPresetId = "nightcore")
        assertTrue(on.autoExplanation.startsWith("Analisando"))
        assertEquals("texto", on.copy(bpm = 120, autoText = "texto").autoExplanation)
        assertEquals("não detectado tem a explicação do pacote", "texto", on.copy(bpm = 0, autoText = "texto").autoExplanation)
        assertEquals("corrigido antes de analisar", "texto", on.copy(manualBpm = 90, autoText = "texto").autoExplanation)
        assertTrue(PlayerUiState(auto = true).autoExplanation.startsWith("Escolha uma velocidade"))
        assertEquals(90, on.copy(bpm = 180, manualBpm = 90).effectiveBpm)
        assertEquals("Ritmo: ~90 BPM (corrigido)", on.copy(bpm = 180, manualBpm = 90).rhythmLabel)
        assertNull(on.copy(bpm = 0).effectiveBpm)
    }

    @Test
    fun exportMeasuresOnlyWhatIsMissing() {
        val rhythm = TrackRhythm.Result(TrackRhythm.Rhythm(120, 1.0), null)
        val plain = ExportJob("content://x/a", "A", slowed)
        assertFalse("preset fixo não precisa de medida", plain.needsAnalysis())
        assertTrue("Automático sem ritmo", plain.copy(effect = slowed.copy(auto = true)).needsAnalysis())
        assertFalse(plain.copy(effect = slowed.copy(auto = true), rhythm = rhythm).needsAnalysis())
        assertFalse("Normal não segue o ritmo", plain.copy(effect = EffectChoice(auto = true)).needsAnalysis())
        val rain = slowed.toggle("rain")!!
        assertTrue("a chuva segue o volume da música", plain.copy(effect = rain).needsAnalysis())
        assertFalse(plain.copy(effect = rain, lufs = -14.0).needsAnalysis())
    }

    @Test
    fun exportEstimateFollowsTheSpeed() {
        val state = PlayerUiState(durationMs = 160_000, speedPresetId = "slowed-reverb", rate = 0.8)
        assertEquals("Arquivo de 3:20, cerca de 38 MB, salvo na pasta Música.", state.exportEstimate)
    }
}
