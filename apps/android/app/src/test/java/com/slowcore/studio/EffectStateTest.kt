package com.slowcore.studio

import com.slowcore.studio.audiofx.PresetCatalog
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectStateTest {

    @After
    fun tearDown() {
        MediaControlBridge.resetEffectState()
    }

    @Test
    fun parsesJsonFromPageWithAmbiencesAndBlockedReasons() {
        val json = """
            {
              "presetId": "slowed-reverb",
              "enabled": true,
              "speed": 0.85,
              "ambiences": ["underwater"],
              "blockedAmbiences": {
                "rain": "Não combina: debaixo d’água a chuva ficaria nítida.",
                "invalido": "Ignorar chave fora do catálogo"
              },
              "effectsLimited": false
            }
        """.trimIndent()

        val state = EffectState.parse(json)!!
        assertEquals("slowed-reverb", state.presetId)
        assertTrue(state.enabled)
        assertEquals(0.85f, state.speed, 0.001f)
        assertEquals("0.85x", state.speedLabel)
        assertEquals(listOf("underwater"), state.ambiences)
        assertEquals(
            "Não combina: debaixo d’água a chuva ficaria nítida.",
            state.blockedReason("rain"),
        )
        assertNull(state.blockedReason("invalido"))
        assertFalse(state.effectsLimited)
    }

    @Test
    fun rejectsBadJsonAndNormalizesUnsafeValues() {
        assertNull(EffectState.parse("não é json"))

        val weird = EffectState.parse(
            """
            {
              "presetId": "desconhecido",
              "enabled": true,
              "speed": 99,
              "ambiences": ["rain", "rain", "bass-boost", "lofi", "invalido"],
              "effectsLimited": false
            }
            """.trimIndent(),
        )!!
        assertEquals("normal", weird.presetId)
        assertEquals(1f, weird.speed, 0.001f)
        assertEquals("1.00x", weird.speedLabel)
        assertEquals(listOf("rain", "bass-boost"), weird.ambiences)

        val disabled = EffectState.parse(
            """
            {
              "presetId": "nightcore",
              "enabled": false,
              "speed": 1.28,
              "ambiences": ["rain"],
              "blockedAmbiences": {"rain": "Escolha uma velocidade antes."}
            }
            """.trimIndent(),
        )!!
        assertEquals("normal", disabled.presetId)
        assertFalse(disabled.enabled)
        assertEquals(1f, disabled.speed, 0.001f)
        assertTrue(disabled.ambiences.isEmpty())
        assertEquals("Escolha uma velocidade antes.", disabled.blockedReason("rain"))

        val limited = EffectState.parse(
            """
            {
              "presetId": "nightcore",
              "enabled": true,
              "speed": 1.28,
              "ambiences": ["rain"],
              "blockedAmbiences": {"rain": "Site limitado."},
              "effectsLimited": true
            }
            """.trimIndent(),
        )!!
        assertTrue(limited.effectsLimited)
        assertEquals("1.28x", limited.speedLabel)
        assertTrue(limited.ambiences.isEmpty())
        assertEquals("Site limitado.", limited.blockedReason("rain"))
    }

    @Test
    fun officialPresetIdsMatchBundledCatalog() {
        val file = File("src/main/assets/${PresetCatalog.ASSET_NAME}")
        assertTrue("Gere os assets Android antes de rodar o teste", file.exists())
        val catalogIds = PresetCatalog.parse(file.readText()).map { it.id }.toSet()
        assertEquals(catalogIds, EffectState.OFFICIAL_PRESET_IDS)
    }

    @Test
    fun commandScriptOnlyAcceptsCatalogIdsForPresetAndAmbience() {
        val presetCmd = MediaCommandScript.setPresetCommand("nightcore")!!
        assertEquals("setPreset:nightcore", presetCmd)
        assertEquals(
            "window.__SLOWCORE_ANDROID_CONTROL__?.setPreset?.('nightcore')",
            MediaCommandScript.build(presetCmd),
        )
        assertEquals(
            "window.__SLOWCORE_ANDROID_CONTROL__?.setPreset?.('normal')",
            MediaCommandScript.build("setPreset:normal"),
        )

        val ambienceCmd = MediaCommandScript.toggleAmbienceCommand("bass-boost")!!
        assertEquals("toggleAmbience:bass-boost", ambienceCmd)
        assertEquals(
            "window.__SLOWCORE_ANDROID_CONTROL__?.toggleAmbience?.('bass-boost')",
            MediaCommandScript.build(ambienceCmd),
        )

        assertNull(MediaCommandScript.setPresetCommand("custom"))
        assertNull(MediaCommandScript.setPresetCommand("alert(1)"))
        assertNull(MediaCommandScript.toggleAmbienceCommand("nightcore"))
        assertNull(MediaCommandScript.toggleAmbienceCommand("normal"))

        assertNull(MediaCommandScript.build("setPreset:alert(1)"))
        assertNull(MediaCommandScript.build("setPreset:'nightcore'"))
        assertNull(MediaCommandScript.build("setPreset:custom"))
        assertNull(MediaCommandScript.build("setPreset:a:b"))
        assertNull(MediaCommandScript.build("toggleAmbience:nightcore"))
        assertNull(MediaCommandScript.build("toggleAmbience:normal"))
        assertNull(MediaCommandScript.build(""))
    }

    @Test
    fun bridgeDeduplicatesEffectStateAndNotifiesListeners() {
        val received = mutableListOf<EffectState>()
        val listener: (EffectState) -> Unit = { state -> received.add(state) }
        MediaControlBridge.addEffectStateListener(listener)
        try {
            val slowed = EffectState(presetId = "slowed-reverb", enabled = true, speed = 0.85f)
            val nightcore = EffectState(presetId = "nightcore", enabled = true, speed = 1.28f)

            MediaControlBridge.updateEffectState(slowed)
            MediaControlBridge.updateEffectState(slowed)
            MediaControlBridge.updateEffectState(nightcore)
            assertEquals(listOf(slowed, nightcore), received)
            assertEquals(nightcore, MediaControlBridge.effectState)

            MediaControlBridge.removeEffectStateListener(listener)
            MediaControlBridge.resetEffectState()
            assertEquals(EffectState.EMPTY, MediaControlBridge.effectState)
            assertEquals(2, received.size)
        } finally {
            MediaControlBridge.removeEffectStateListener(listener)
        }
    }
}
