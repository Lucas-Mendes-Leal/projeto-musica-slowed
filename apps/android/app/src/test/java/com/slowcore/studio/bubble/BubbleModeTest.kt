package com.slowcore.studio.bubble

import com.slowcore.studio.EffectState
import com.slowcore.studio.audiofx.NativePresetSettings
import com.slowcore.studio.audiofx.PresetCatalog
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleModeTest {

    private val catalog: List<NativePresetSettings> by lazy {
        val file = File("src/main/assets/${PresetCatalog.ASSET_NAME}")
        assertTrue("Gere o catálogo com `npm run build:android-assets` antes dos testes", file.exists())
        PresetCatalog.parse(file.readText())
    }

    @Test
    fun choosesPanelAccordingToWhoIsPlaying() {
        assertEquals(BubbleMode.SLOWCORE, BubbleMode.choose(appSessionActive = true, appPlaying = true, otherAppPlaying = false))
        assertEquals(BubbleMode.SLOWCORE, BubbleMode.choose(appSessionActive = true, appPlaying = true, otherAppPlaying = true))
        assertEquals(BubbleMode.OTHER_APPS, BubbleMode.choose(appSessionActive = true, appPlaying = false, otherAppPlaying = true))
        assertEquals(BubbleMode.SLOWCORE, BubbleMode.choose(appSessionActive = true, appPlaying = false, otherAppPlaying = false))
        assertEquals(BubbleMode.OTHER_APPS, BubbleMode.choose(appSessionActive = false, appPlaying = false, otherAppPlaying = false))
        assertEquals(BubbleMode.OTHER_APPS, BubbleMode.choose(appSessionActive = false, appPlaying = false, otherAppPlaying = true))
    }

    @Test
    fun disablesNativeEffectsInSlowCoreModeToAvoidDoubleEffect() {
        assertFalse(BubbleMode.shouldApplyNativeEffects(BubbleMode.SLOWCORE))
        assertTrue(BubbleMode.shouldApplyNativeEffects(BubbleMode.OTHER_APPS))
    }

    @Test
    fun buildsSpeedAndAmbienceChipsFromOfficialCatalog() {
        val speeds = BubbleMode.speedChips(catalog)
        assertEquals(
            listOf("normal", "slowed-reverb", "super-slowed", "ultra-slowed", "daycore", "nightcore", "sped-up"),
            speeds.map { it.presetId },
        )
        assertEquals("Slowed + Reverb", speeds.first { it.presetId == "slowed-reverb" }.label)
        assertEquals("Nightcore", speeds.first { it.presetId == "nightcore" }.label)

        val ambiences = BubbleMode.ambienceChips(catalog)
        assertEquals(BubbleMode.AMBIENCE_PANEL_IDS, ambiences.map { it.presetId })
        assertEquals(12, ambiences.size)
        assertEquals("Chuva", ambiences.first { it.presetId == "rain" }.label)
        assertTrue(ambiences.all { it.isAmbience })
    }

    @Test
    fun formatsHeaderSummaryAndNotificationFromEffectState() {
        assertEquals("SlowCore", BubbleMode.formatHeader(""))
        assertEquals("SlowCore", BubbleMode.formatHeader("SlowCore Studio"))
        assertEquals("SlowCore · Faixa Sintética", BubbleMode.formatHeader("Faixa Sintética"))

        val normal = EffectState.EMPTY
        assertEquals("Normal · 1.00x", BubbleMode.formatSummary(normal, catalog))
        assertNull(BubbleMode.formatNotificationEffect(normal, catalog))

        val slowed = EffectState(presetId = "slowed-reverb", enabled = true, speed = 0.85f)
        assertEquals("Slowed + Reverb · 0.85x", BubbleMode.formatSummary(slowed, catalog))
        assertEquals("Slowed + Reverb (0.85x)", BubbleMode.formatNotificationEffect(slowed, catalog))

        val slowedRain = EffectState(
            presetId = "slowed-reverb",
            enabled = true,
            speed = 0.85f,
            ambiences = listOf("rain"),
        )
        assertEquals("Slowed + Reverb + Chuva · 0.85x", BubbleMode.formatSummary(slowedRain, catalog))
        assertEquals("Slowed + Reverb + Chuva (0.85x)", BubbleMode.formatNotificationEffect(slowedRain, catalog))

        val customMix = EffectState(
            presetId = "custom",
            enabled = true,
            speed = 1.2f,
            ambiences = listOf("bass-boost", "rain"),
        )
        assertEquals(
            "Personalizado + Bass Boosted + Chuva · 1.20x",
            BubbleMode.formatSummary(customMix, catalog),
        )

        // Só ambientes, sem velocidade: não aparece "Normal + ..."
        val ambienceOnly = EffectState(
            presetId = "normal",
            enabled = true,
            speed = 1f,
            ambiences = listOf("lofi", "rain"),
        )
        assertEquals("Lo-Fi Vinil + Chuva · 1.00x", BubbleMode.formatSummary(ambienceOnly, catalog))
    }

    @Test
    fun definesEffectsAndMorePanelTabsInOrder() {
        assertEquals(listOf(BubblePanelTab.EFFECTS, BubblePanelTab.MORE), BubblePanelTab.entries)
    }
}
