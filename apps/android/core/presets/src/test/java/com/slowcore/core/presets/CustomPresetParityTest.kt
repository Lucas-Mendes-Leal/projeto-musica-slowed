package com.slowcore.core.presets

import java.io.File
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** N5.3c: a categoria dos personalizados e a mistura com ambientes são as do pacote (`custom-mix-cases.json`). */
class CustomPresetParityTest {
    private val schemaDir = File(System.getProperty("slowcore.schemaDir") ?: "../../../../packages/audio-presets/schema")

    private fun preset(settings: AudioSettings, family: String? = null) = CustomPreset("id", "Meu", family, "", settings)

    @Test
    fun everyCaseMatches() {
        val cases = JSONArray(File(schemaDir, "custom-mix-cases.json").readText())
        assertEquals(60, cases.length())
        var pairs = 0
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val base = readSettings(c.getJSONObject("base"))
            assertEquals("categoria $i", c.getString("family"), preset(base).kind)
            val mixes = c.getJSONArray("mixes")
            for (j in 0 until mixes.length()) {
                val mix = mixes.getJSONObject(j)
                val ids = mix.getJSONArray("ambiences").let { a -> (0 until a.length()).map(a::getString) }
                val expected = readSettings(mix.getJSONObject("output"))
                if (expected.secondAmbienceId != null) pairs++
                assertEquals("caso $i $ids", expected, preset(base, CustomPreset.SLOWED).settingsWith(ids))
            }
        }
        assertTrue("há pares que combinam nos casos: $pairs", pairs > 20)
    }

    @Test
    fun onlySpeedOnesMix() {
        val slow = PresetCatalog.byId("slowed-reverb")!!.settings
        assertTrue(preset(slow).canMix)
        assertTrue(preset(slow, CustomPreset.NIGHTCORE).canMix)
        // a categoria escolhida vale mais que a velocidade
        val calm = preset(slow, CustomPreset.ATMOSPHERIC)
        assertFalse(calm.canMix)
        assertEquals(CustomPreset.pure(slow), calm.settingsWith(listOf("rain")))
        assertFalse(preset(PresetCatalog.byId("normal")!!.settings).canMix)
    }
}
