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
            listOf("Reverb Sala", "Bass Boost", "Lo-Fi Vinil", "Debaixo d'Água", "Rádio Antigo", "Normal"),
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
}
