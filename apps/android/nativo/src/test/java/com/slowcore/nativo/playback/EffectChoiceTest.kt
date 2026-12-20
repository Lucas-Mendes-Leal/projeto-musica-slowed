package com.slowcore.nativo.playback

import com.slowcore.core.audio.TrackRhythm
import com.slowcore.core.presets.AmbienceMix
import com.slowcore.core.presets.AutoBpm
import com.slowcore.core.presets.CustomPreset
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
    fun ambiencesAlsoPlayWithoutSpeed() {
        val normal = EffectChoice()
        assertTrue(normal.isOriginal)
        assertFalse(normal.engine.effectsOn) // Normal: som original
        val rain = normal.toggle("rain")!!
        assertFalse(rain.isOriginal)
        assertEquals(normal.only("rain"), rain)
        assertEquals(SpeedChoice.engineFor(PresetCatalog.byId("rain")!!.settings), rain.engine)
        assertTrue(rain.engine.effectsOn)
        assertEquals("a velocidade do próprio ambiente", 0.95f, normal.only("lofi").engine.speed)
        // dois: a mistura da Bolha, com as mesmas regras
        val two = rain.toggle("cassette")!!
        assertEquals(SpeedChoice.engineFor(AmbienceMix.combineAlone("cassette", "rain")), two.engine)
        assertNull(rain.toggle("underwater"))
        assertEquals("Fita Cassete + Chuva", two.title)
        assertEquals("Fita Cassete + Chuva", two.label)
        // escolher uma velocidade mistura; tirar os ambientes volta ao original
        assertEquals(EffectChoice("slowed-reverb", listOf("cassette", "rain")), two.withSpeed("slowed-reverb"))
        assertTrue(two.withoutAmbiences().isOriginal)
        assertEquals("o cartão deixa só o ambiente", rain, slowed.toggle("lofi")!!.only("rain"))
    }

    @Test
    fun automaticAdjustsASingleAmbienceToTheTimbre() {
        val timbre = AutoBpm.SpectralProfile(48.9, 25.3, 1.81, 3233.0)
        val rain = EffectChoice(auto = true).only("rain")
        assertTrue(rain.autoActive)
        assertFalse("a velocidade não segue o ritmo", rain.followsRhythm)
        assertEquals(SpeedChoice.engineFor(AutoBpm.compute("rain", 150, timbre).settings), rain.engineFor(150, timbre))
        assertEquals(rain.engineFor(70, timbre), rain.engineFor(150, timbre))
        assertEquals(rain.engine, rain.engineFor(null, null))
        // o Lo-Fi tem faixa de ritmo no catálogo: a velocidade dele muda com a música
        val lofi = rain.only("lofi")
        assertTrue(lofi.followsRhythm)
        assertEquals(SpeedChoice.engineFor(AutoBpm.compute("lofi", 70, timbre).settings), lofi.engineFor(70, timbre))
        assertTrue(lofi.engineFor(70, null).speed != lofi.engineFor(150, null).speed)
        assertTrue("toda velocidade segue o ritmo", PresetCatalog.speedPresetIds.all { EffectChoice(it, auto = true).followsRhythm })
        // dois ambientes sem velocidade: mistura fixa do catálogo
        val two = rain.toggle("cassette")!!
        assertFalse(two.autoActive)
        assertEquals(two.engine, two.engineFor(150, timbre))
    }

    @Test
    fun movingAControlMakesACustomEffect() {
        val timbre = AutoBpm.SpectralProfile(48.9, 25.3, 1.81, 3233.0)
        val auto = slowed.copy(auto = true).toggle("rain")!!
        val heard = auto.settingsFor(150, timbre)
        val custom = auto.withCustom(heard.copy(bassBoostDb = 9.0))
        assertTrue(custom.isCustom)
        assertFalse("o Automático desliga", custom.auto || custom.autoActive || custom.followsRhythm)
        assertFalse(custom.isOriginal)
        // o resto continua como estava tocando, com a chuva do ambiente
        assertEquals(auto.engineFor(150, timbre).copy(bassBoostDb = 9f), custom.engine)
        assertTrue(custom.engine.rainLevel > 0)
        assertEquals("igual em todas as músicas", custom.engine, custom.engineFor(70, timbre))
        assertNull("não mistura", custom.toggle("cassette"))
        assertEquals("Personalizado", custom.title)
        assertEquals("Personalizado " + SpeedChoice.rateLabel(custom.engine.rate), custom.label)
        assertEquals(listOf("custom"), custom.presetIds)
        // sair dele: religar o Automático, escolher uma velocidade ou o Normal
        assertEquals(auto, custom.withAuto(true))
        assertEquals(EffectChoice("nightcore", listOf("rain")), custom.withSpeed("nightcore"))
        assertEquals(EffectChoice(), custom.withSpeed("normal"))
        assertFalse(custom.only("lofi").isCustom)
        // guardado e lido de volta, e dentro dos limites
        assertEquals(custom, EffectChoice.of(custom.speedId, custom.ambiences, custom.auto, AudioSettingsJson.read(AudioSettingsJson.write(custom.custom!!))))
        assertEquals(10f, custom.withCustom(heard.copy(bassBoostDb = 99.0)).engine.bassBoostDb)
    }

    @Test
    fun theOriginalSoundBecomesCustomToo() {
        val custom = EffectChoice().withCustom(PlayerUiState().settings.copy(speed = 0.9))
        assertTrue(custom.engine.effectsOn)
        assertEquals(0.9f, custom.engine.speed)
        val state = PlayerUiState(isCustom = true, settings = custom.custom!!)
        assertEquals("Personalizado · 0,9x", state.effectLabel)
        assertEquals(custom, state.effect)
        assertTrue(state.autoExplanation, state.autoExplanation.endsWith("volta para: Normal."))
    }

    @Test
    fun theNameOfTheFileAndOfTheScreenFollowTheEffect() {
        assertEquals(listOf("normal"), EffectChoice().presetIds)
        assertEquals(listOf("slowed-reverb", "rain"), slowed.toggle("rain")!!.presetIds)
        assertEquals(listOf("rain"), EffectChoice().only("rain").presetIds)
        assertEquals("Lo-Fi Vinil · 0,95x", PlayerUiState(ambienceIds = listOf("lofi")).effectLabel)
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
        assertEquals(EffectChoice(ambiences = listOf("rain")), EffectChoice.of("normal", listOf("rain")))
        assertEquals(EffectChoice(ambiences = listOf("lofi")), EffectChoice.of("lofi", null)) // como o app antigo guarda
        assertEquals(EffectChoice(), EffectChoice.of("???", null))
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
    fun savedPresetMixesAndGoesAway() {
        val base = PresetCatalog.byId("slowed-reverb")!!.settings.copy(speed = 0.77)
        val mine = CustomPreset("custom-1", "Meu", CustomPreset.SLOWED, "", CustomPreset.pure(base))
        val auto = EffectChoice("nightcore", listOf("rain"), auto = true)
        val pure = auto.withSaved(mine)
        assertEquals(EffectChoice("nightcore", saved = mine), pure)
        assertEquals(mine.settings, pure.settingsFor(170, null))
        assertEquals(listOf("Meu", "Meu 0,77x"), listOf(pure.title, pure.label))
        assertFalse(pure.isOriginal || pure.fromCatalog || pure.followsRhythm)
        // até 2 ambientes por cima, e Nenhum volta ao que foi salvo
        val rain = pure.toggle("rain")!!
        assertEquals("Meu + Chuva", rain.title)
        assertEquals(mine.settingsWith(listOf("rain")), rain.settingsFor(null, null))
        assertEquals(listOf("custom", "rain"), rain.presetIds)
        assertEquals(pure, rain.withoutAmbiences())
        assertEquals(rain, EffectChoice.of("nightcore", listOf("rain"), auto = true, saved = mine))
        // excluído: o mesmo som, sem mistura
        assertEquals(rain.engine, rain.detached().engine)
        assertTrue(rain.detached().isCustom)
        assertNull(rain.detached().saved)
        assertEquals(auto, auto.detached())
        // sair dele
        assertEquals(EffectChoice("sped-up", listOf("rain")), rain.withSpeed("sped-up"))
        assertEquals(EffectChoice("nightcore", auto = true), pure.withAuto(true))
        assertEquals(pure, pure.withAuto(false))
        assertNull(rain.withCustom(base).saved)
        // um de Ambiente toca, mas não mistura
        val calm = mine.copy(family = CustomPreset.ATMOSPHERIC)
        assertNull(auto.withSaved(calm).toggle("rain"))
        assertEquals(emptyList<String>(), auto.withSaved(calm, keepAmbiences = true).ambiences)
        assertEquals(listOf("rain"), auto.withSaved(mine, keepAmbiences = true).ambiences)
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
    fun comparingKeepsTheChosenEffect() {
        val state = PlayerUiState(queueTitles = listOf("A"), durationMs = 160_000, speedPresetId = "slowed-reverb", rate = 0.8)
        assertTrue(state.canCompare)
        val comparing = state.copy(comparing = true)
        assertEquals("Ouvindo sem efeito" to "1x", comparing.effectLabel to comparing.rateLabel)
        assertEquals("o que se exporta continua com efeito", state.exportEstimate, comparing.exportEstimate)
        assertEquals(state.effect to state.speedLabel, comparing.effect to comparing.speedLabel)
        assertFalse("sem efeito não há o que comparar", state.copy(speedPresetId = "normal").canCompare)
        assertFalse(state.copy(queueTitles = emptyList()).canCompare)
    }

    @Test
    fun exportEstimateFollowsTheSpeed() {
        val state = PlayerUiState(durationMs = 160_000, speedPresetId = "slowed-reverb", rate = 0.8)
        assertEquals("Arquivo de 3:20, cerca de 38 MB, salvo na pasta Música.", state.exportEstimate)
    }
}
