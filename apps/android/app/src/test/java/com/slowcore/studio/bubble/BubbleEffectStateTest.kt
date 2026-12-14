package com.slowcore.studio.bubble

import com.slowcore.studio.audiofx.AudioSessionInfo
import com.slowcore.studio.audiofx.NativePresetSettings
import com.slowcore.studio.audiofx.PresetCatalog
import com.slowcore.studio.audiofx.SessionSource
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleEffectStateTest {

    private val catalog: List<NativePresetSettings> by lazy {
        PresetCatalog.parse(File("src/main/assets/${PresetCatalog.ASSET_NAME}").readText())
    }

    @Test
    fun chipsFollowDesignOrderAndExistInCatalog() {
        val state = BubbleEffectState(catalog)
        assertEquals(
            listOf(
                "Reverb Sala", "Normal", "Lo-Fi Vinil", "Quarto ao Lado", "Debaixo d'Água", "Rádio Antigo",
                "Shopping Vazio", "Show ao Vivo", "Bass Boost", "Phonk", "Chuva", "Tempestade",
            ),
            state.chips.map { it.label },
        )
        assertEquals("slowed-reverb", state.selectedPresetId)
        assertTrue(state.enabled)
    }

    @Test
    fun selectingPresetMovesSlidersToPresetValues() {
        val state = BubbleEffectState(catalog)
        assertTrue(state.selectPreset("bass-boost"))
        assertEquals(0, state.echoPercent)
        assertEquals("+7 dB", state.bassLabel())
        assertEquals("Bass Boost", state.currentLabel())

        assertTrue(state.selectPreset("underwater"))
        assertEquals("45%", state.echoLabel())
        assertFalse(state.selectPreset("nao-existe"))
        assertEquals("underwater", state.selectedPresetId)
    }

    @Test
    fun ambienceChipsMixUpToTwoAndExplainDimmedOnes() {
        val state = BubbleEffectState(catalog)
        val chip = { id: String -> state.chips.first { it.presetId == id } }
        // Reverb Sala ativo: o primeiro ambiente entra sozinho
        assertNull(state.toggleAmbience("bass-boost"))
        assertEquals(listOf("bass-boost"), state.selectedAmbiences)
        assertNull(state.toggleAmbience("lofi"))
        assertEquals("lofi+bass-boost", state.selectedPresetId)
        assertEquals("Lo-Fi Vinil + Bass Boost", state.currentLabel())
        assertTrue(state.plan().active)
        assertFalse("mistura sem velocidade", state.plan().ignoresSpeed)

        // terceiro de outro grupo: apagado com o motivo; mesmo grupo troca
        assertTrue(state.chipStatus(chip("empty-mall")).disabled)
        assertEquals("Máximo de 2 ambientes: desmarque um para trocar.", state.toggleAmbience("empty-mall"))
        assertFalse(state.chipStatus(chip("phonk-drive")).disabled)
        assertNull(state.toggleAmbience("underwater"))
        assertEquals(listOf("underwater", "bass-boost"), state.selectedAmbiences)

        // par bloqueado: Rádio Antigo com graves
        assertNull(state.toggleAmbience("underwater"))
        val radio = state.chipStatus(chip("vintage-radio"))
        assertTrue(radio.disabled)
        assertTrue(radio.reason!!.startsWith("Não combina"))

        // tirar o ultimo volta para Normal; Reverb Sala limpa os ambientes
        assertNull(state.toggleAmbience("bass-boost"))
        assertEquals("normal", state.selectedPresetId)
        state.toggleAmbience("concert-hall")
        state.selectPreset("slowed-reverb")
        assertTrue(state.selectedAmbiences.isEmpty())
        assertTrue(state.chipStatus(chip("slowed-reverb")).active)

        // a mistura volta igual depois de fechar a Bolha
        state.toggleAmbience("phonk-drive")
        state.toggleAmbience("muffled")
        val restored = BubbleEffectState(catalog).apply { restore(state.toSnapshot()) }
        assertEquals("muffled+phonk-drive", restored.selectedPresetId)
        assertFalse(restored.selectPreset("vintage-radio+bass-boost"))
    }

    @Test
    fun rainChipsPlayTheLoopBesideTheMusicAndKeepItAfterSliders() {
        val state = BubbleEffectState(catalog)
        assertNull(state.rainLoop())
        assertEquals(0f, state.rainGain(), 0f)

        assertNull(state.toggleAmbience("bass-boost"))
        assertNull(state.toggleAmbience("rain"))
        assertEquals("bass-boost+rain", state.selectedPresetId)
        assertEquals("Bass Boost + Chuva", state.currentLabel())
        assertEquals("rain", state.rainLoop()?.presetId)
        // nível padrão 0,5: chuva calma 8 dB abaixo do arquivo
        assertEquals(0.398f, state.rainGain(), 0.001f)

        // mesmo grupo troca; Debaixo d'Água não combina com chuva
        assertNull(state.toggleAmbience("storm"))
        assertEquals("storm", state.rainLoop()?.presetId)
        assertTrue(state.chipStatus(state.chips.first { it.presetId == "underwater" }).disabled)

        // volume em passos de 5 %, de 0 a 100 %
        state.setRainPercent(73)
        assertEquals(75, state.rainPercent)
        assertEquals("75%", state.rainLabel())
        state.setRainPercent(140)
        assertEquals(1f, state.rainLevel, 0f)
        assertEquals("teto: nunca acima do arquivo", 1f, state.rainGain(), 0f)
        state.setRainPercent(0)
        assertEquals(0f, state.rainGain(), 0f)
        state.setRainPercent(40)

        // mexer no eco deixa de marcar o chip, mas a chuva continua (e volta ao reabrir)
        state.setEchoPercent(30)
        assertNull(state.selectedPresetId)
        assertEquals("storm", state.rainLoop()?.presetId)
        val restored = BubbleEffectState(catalog).apply { restore(state.toSnapshot()) }
        assertEquals("storm", restored.rainLoop()?.presetId)
        assertEquals(40, restored.rainPercent)
        assertEquals(30, restored.echoPercent)

        // escolher outro chip sem chuva desliga o loop
        restored.selectPreset("slowed-reverb")
        assertNull(restored.rainLoop())
        state.toggleAmbience("lofi")
        assertNull(state.rainLoop())
    }

    @Test
    fun slidersCreateManualAdjustWithinSafeLimits() {
        val state = BubbleEffectState(catalog)
        state.selectPreset("normal")
        assertFalse("Normal = sem efeito", state.plan().active)

        state.setBassDb(25f)
        assertNull(state.selectedPresetId)
        assertEquals("Ajuste manual", state.currentLabel())
        assertEquals("+10 dB", state.bassLabel())
        assertTrue("ajuste manual a partir do Normal deve agir", state.plan().active)

        state.setBassDb(-9f)
        assertEquals("-6 dB", state.bassLabel())
        state.setBassDb(2.3f)
        assertEquals("+2,5 dB", state.bassLabel())

        state.setEchoPercent(150)
        assertEquals(80, state.echoPercent)
        val reverb = state.plan().reverb
        assertTrue("eco sem sala vira sala pequena", reverb != null)
    }

    @Test
    fun turningOffBypassesEverything() {
        val state = BubbleEffectState(catalog)
        state.setEnabled(false)
        val plan = state.plan()
        assertFalse(plan.active)
        assertNull(plan.reverb)
        assertNull(state.ignoredFeaturesNotice())
    }

    @Test
    fun speedPresetsShowHonestNotice() {
        val state = BubbleEffectState(catalog)
        assertEquals(
            "No SlowCore este efeito também usa velocidade. Sobre outros apps: só Reverb e EQ.",
            state.ignoredFeaturesNotice(),
        )
        state.selectPreset("lofi")
        assertEquals(
            "No SlowCore este efeito também usa velocidade e saturação. Sobre outros apps: só Reverb e EQ.",
            state.ignoredFeaturesNotice(),
        )
        state.selectPreset("normal")
        assertNull(state.ignoredFeaturesNotice())
    }

    @Test
    fun snapshotRestoresPresetOrManualAdjust() {
        val first = BubbleEffectState(catalog)
        first.selectPreset("vintage-radio")
        first.setEnabled(false)
        val restoredPreset = BubbleEffectState(catalog).apply { restore(first.toSnapshot()) }
        assertEquals("vintage-radio", restoredPreset.selectedPresetId)
        assertFalse(restoredPreset.enabled)

        first.setEnabled(true)
        first.setEchoPercent(30)
        first.setBassDb(4f)
        val restoredManual = BubbleEffectState(catalog).apply { restore(first.toSnapshot()) }
        assertNull(restoredManual.selectedPresetId)
        assertEquals(30, restoredManual.echoPercent)
        assertEquals("+4 dB", restoredManual.bassLabel())
    }

    @Test
    fun detectionLineExplainsEachLayer() {
        assertEquals(
            BubbleDetectionText.Tone.WAITING,
            BubbleDetectionText.describe(null, null).tone,
        )
        assertEquals(
            "Detectado: YouTube Music",
            BubbleDetectionText.describe(AudioSessionInfo(5, "pkg", SessionSource.BROADCAST), "YouTube Music").text,
        )
        assertEquals(
            "Mix global do aparelho",
            BubbleDetectionText.describe(AudioSessionInfo(0, null, SessionSource.GLOBAL_MIX), null).text,
        )
        assertEquals(
            "Detectado: Spotify (avançado)",
            BubbleDetectionText.describe(AudioSessionInfo(7, "pkg", SessionSource.ADVANCED), "Spotify").text,
        )
    }

    @Test
    fun bubbleSnapsToNearestEdgeAndPanelStaysOnScreen() {
        assertEquals(8, BubbleSnap.snapX(currentX = 100, bubbleWidth = 140, screenWidth = 1080, margin = 8))
        assertEquals(932, BubbleSnap.snapX(currentX = 700, bubbleWidth = 140, screenWidth = 1080, margin = 8))
        assertEquals(8, BubbleSnap.clampY(-50, 140, areaTop = 0, areaBottom = 2000, margin = 8))
        assertEquals(1852, BubbleSnap.clampY(5000, 140, areaTop = 0, areaBottom = 2000, margin = 8))
        // Card alto perto do rodapé sobe para não ficar atrás da barra de navegação
        assertEquals(390, BubbleSnap.clampY(650, 1100, areaTop = 70, areaBottom = 1500, margin = 10))
        // Card maior que a área: encosta no topo livre
        assertEquals(80, BubbleSnap.clampY(650, 1600, areaTop = 70, areaBottom = 1500, margin = 10))
        assertEquals(8, BubbleSnap.panelX(8, 140, 760, 1080, 8))
        assertEquals(312, BubbleSnap.panelX(932, 140, 760, 1080, 8))
        assertEquals(0, BubbleSnap.panelX(932, 140, 1200, 1080, 8))
    }

    @Test
    fun panelWidthAdaptsToLargeFontScaleAndSmallScreens() {
        assertEquals(288, BubbleSnap.panelWidthDp(288, fontScale = 1.0f, screenWidthDp = 360, marginDp = 8))
        val scaled135 = BubbleSnap.panelWidthDp(288, fontScale = 1.35f, screenWidthDp = 360, marginDp = 8)
        assertTrue(scaled135 in 321..336)
        assertEquals(336, BubbleSnap.panelWidthDp(288, fontScale = 1.5f, screenWidthDp = 360, marginDp = 8))
        // Em tela estreita de 320 dp com margem 8 dp, nunca excede 304 dp
        assertEquals(304, BubbleSnap.panelWidthDp(288, fontScale = 1.5f, screenWidthDp = 320, marginDp = 8))
        assertEquals(288, BubbleSnap.panelWidthDp(288, fontScale = Float.NaN, screenWidthDp = 360, marginDp = 8))
        assertEquals(288, BubbleSnap.panelWidthDp(288, fontScale = 0.85f, screenWidthDp = 360, marginDp = 8))
    }
}
