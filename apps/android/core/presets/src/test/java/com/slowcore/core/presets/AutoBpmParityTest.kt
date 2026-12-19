package com.slowcore.core.presets

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * N4.10b: o modo Automático do Kotlin é o do pacote. Confere os ajustes e as explicações de todos os casos
 * de `auto-bpm-cases.json`, que um teste do TypeScript gera com o código real (`autoBpm.ts`).
 */
class AutoBpmParityTest {
    private val schemaDir = File(System.getProperty("slowcore.schemaDir") ?: "../../../../packages/audio-presets/schema")

    @Test
    fun everyCaseMatches() {
        val cases = JSONArray(File(schemaDir, "auto-bpm-cases.json").readText())
        assertTrue("poucos casos: ${cases.length()}", cases.length() > 500)
        var mixes = 0
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val id = c.getString("presetId")
            val timbre = c.optJSONObject("timbre")?.let {
                AutoBpm.SpectralProfile(it.getDouble("subBassPct"), it.getDouble("muddinessPct"), it.getDouble("sibilancePct"), it.getDouble("brightnessHz"))
            }
            val got = AutoBpm.compute(id, c.intOrNull("bpm"), timbre)
            val where = "$id, ${c.opt("bpm")} BPM, $timbre, ${c.optJSONArray("mix")}"
            assertEquals(where, c.intOrNull("detectedBpm"), got.detectedBpm)
            assertEquals(where, c.getInt("targetBpm"), got.targetBpm)
            assertEquals(where, c.getDouble("recommendedSpeed"), got.recommendedSpeed, 0.0)
            assertEquals(where, c.getBoolean("clamped"), got.clamped)
            assertEquals(where, c.getString("explanation"), got.explanation)
            val mix = c.optJSONArray("mix")
            val settings = if (mix == null) got.settings else {
                mixes++
                AmbienceMix.mixInto(got.settings, mix.getString(0), if (mix.isNull(1)) null else mix.getString(1))
            }
            val want = c.getJSONObject("settings")
            assertEquals(where, want.getString("reverbRoom"), settings.reverbRoom)
            val numbers = mapOf(
                "speed" to settings.speed, "reverbWet" to settings.reverbWet, "bassBoostDb" to settings.bassBoostDb,
                "midGainDb" to settings.midGainDb, "trebleGainDb" to settings.trebleGainDb,
                "highPassHz" to settings.highPassHz, "lowPassHz" to settings.lowPassHz,
            )
            for ((field, value) in numbers) assertEquals("$where: $field", want.getDouble(field), value, 0.0)
            // o resto continua o do preset
            if (mix == null) {
                val p = PresetCatalog.byId(id)!!.settings
                val s = got.settings
                val same = s.copy(
                    speed = p.speed, reverbWet = p.reverbWet, bassBoostDb = p.bassBoostDb, midGainDb = p.midGainDb,
                    trebleGainDb = p.trebleGainDb, highPassHz = p.highPassHz, lowPassHz = p.lowPassHz,
                )
                assertEquals(where, p, same)
            }
        }
        assertEquals(21, mixes)
        println("modo Automático: ${cases.length()} casos iguais ao pacote")
    }

    private fun JSONObject.intOrNull(key: String): Int? = if (isNull(key)) null else getInt(key)
}
