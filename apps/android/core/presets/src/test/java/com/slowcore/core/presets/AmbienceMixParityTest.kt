package com.slowcore.core.presets

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * N4.6d: a mistura de velocidade + ambientes do Kotlin é a do pacote. Confere todas as misturas
 * prontas que o pacote exporta (`preset-combinations.json`, `preset-pair-combinations.json`) e os
 * toques nos chips e os pares de `bubble-ambience-mixes.json`, com os mesmos motivos.
 */
class AmbienceMixParityTest {
    private val schemaDir = File(System.getProperty("slowcore.schemaDir") ?: "../../../../packages/audio-presets/schema")
    private fun json(name: String) = File(schemaDir, name).readText()
    private val catalog = PresetCatalogParityTest()

    private fun stringsOrNull(a: JSONArray?) = a?.let { arr -> (0 until arr.length()).map { arr.getString(it) } }
    private fun JSONObject.stringOrNull(key: String): String? = if (isNull(key) || !has(key)) null else getString(key)

    @Test
    fun everySingleAmbienceMixMatches() {
        val entries = JSONArray(json("preset-combinations.json"))
        assertEquals(91, entries.length())
        for (i in 0 until entries.length()) {
            val e = entries.getJSONObject(i)
            val speed = e.getString("speedId")
            val ambience = e.stringOrNull("ambienceId")
            val where = "$speed + $ambience"
            catalog.assertSettings(where, e.getJSONObject("settings"), AmbienceMix.combine(speed, ambience))
            assertEquals(where, e.getString("label"), AmbienceMix.label(speed, ambience))
        }
    }

    @Test
    fun everyAmbiencePairMixMatches() {
        val entries = JSONArray(json("preset-pair-combinations.json"))
        assertEquals(306, entries.length())
        for (i in 0 until entries.length()) {
            val e = entries.getJSONObject(i)
            val speed = e.getString("speedId")
            val a = e.getString("ambienceId")
            val b = e.getString("secondAmbienceId")
            val where = "$speed + $a + $b"
            catalog.assertSettings(where, e.getJSONObject("settings"), AmbienceMix.combine(speed, a, b))
            // a ordem dos toques não muda o resultado
            catalog.assertSettings("$where (ao contrário)", e.getJSONObject("settings"), AmbienceMix.combine(speed, b, a))
            assertEquals(where, e.getString("label"), AmbienceMix.label(speed, a, b))
        }
    }

    @Test
    fun ambiencesWithoutSpeedMatch() {
        val mixes = JSONObject(json("bubble-ambience-mixes.json")).getJSONArray("mixes")
        assertEquals(63, mixes.length()) // 12 sozinhos e os 51 pares que combinam
        for (i in 0 until mixes.length()) {
            val e = mixes.getJSONObject(i)
            val a = e.getString("ambienceId")
            val b = e.stringOrNull("secondAmbienceId")
            catalog.assertSettings("$a + $b", e.getJSONObject("settings"), AmbienceMix.combineAlone(a, b))
            assertEquals("$a + $b", e.getString("label"), AmbienceMix.labelAlone(a, b))
        }
    }

    @Test
    fun chipTogglesAndPairsMatch() {
        val rules = JSONObject(json("bubble-ambience-mixes.json"))
        val toggles = rules.getJSONArray("toggles")
        assertEquals(768, toggles.length())
        for (i in 0 until toggles.length()) {
            val t = toggles.getJSONObject(i)
            val selected = stringsOrNull(t.getJSONArray("selected"))!!
            val tap = t.getString("tap")
            val got = AmbienceMix.toggle(selected, tap)
            val where = "$selected + $tap"
            assertEquals(where, t.getBoolean("ok"), got.ok)
            if (got.ok) assertEquals(where, stringsOrNull(t.optJSONArray("ids")), got.ids)
            assertEquals(where, t.stringOrNull("reason"), got.reason)
            val chip = AmbienceMix.chipStatus(selected, tap)
            assertEquals(where, tap in selected, chip.active)
            assertEquals(where, !t.getBoolean("ok"), chip.disabled)
        }
        val pairs = rules.getJSONArray("pairs")
        assertEquals(66, pairs.length())
        for (i in 0 until pairs.length()) {
            val p = pairs.getJSONObject(i)
            val a = p.getString("a")
            val b = p.getString("b")
            val got = AmbienceMix.canCombine(a, b)
            assertEquals("$a + $b", p.getBoolean("ok"), got.ok)
            assertEquals("$a + $b", p.stringOrNull("reason"), got.reason)
            assertEquals("$a + $b", stringsOrNull(p.getJSONArray("ordered")), AmbienceMix.order(a, b))
        }
    }
}
