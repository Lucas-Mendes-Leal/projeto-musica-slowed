package com.slowcore.core.presets

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** N5.3b: os limites dos ajustes livres são os do pacote (`audio-clamp-cases.json`, gerado com o código real). */
class AudioClampParityTest {
    private val schemaDir = File(System.getProperty("slowcore.schemaDir") ?: "../../../../packages/audio-presets/schema")

    @Test
    fun everyCaseMatches() {
        val cases = JSONArray(File(schemaDir, "audio-clamp-cases.json").readText())
        assertEquals(160, cases.length())
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            assertEquals("caso $i", readSettings(c.getJSONObject("output")), AudioClamp.clamp(readSettings(c.getJSONObject("input"))))
        }
    }

    @Test
    fun strangeValuesBecomeTheDefaults() {
        val normal = PresetCatalog.byId("normal")!!.settings
        val odd = normal.copy(presetId = "???", speed = Double.NaN, reverbRoom = "???", reverbWet = 0.5, lowPassHz = Double.POSITIVE_INFINITY)
        assertEquals(normal, AudioClamp.clamp(odd))
        for (p in PresetCatalog.presets) assertEquals("o catálogo já está nos limites: ${p.id}", p.settings, AudioClamp.clamp(p.settings))
    }
}

private fun JSONObject.text(name: String): String? = if (has(name)) getString(name) else null

/** Os ajustes como estão nos casos do pacote, sem passar pelos limites. */
internal fun readSettings(o: JSONObject) = AudioSettings(
    presetId = o.getString("presetId"),
    enabled = o.getBoolean("enabled"),
    speed = o.getDouble("speed"),
    preservePitch = o.getBoolean("preservePitch"),
    pitchSemitones = o.getDouble("pitchSemitones"),
    reverbRoom = o.getString("reverbRoom"),
    reverbWet = o.getDouble("reverbWet"),
    bassBoostDb = o.getDouble("bassBoostDb"),
    midGainDb = o.getDouble("midGainDb"),
    trebleGainDb = o.getDouble("trebleGainDb"),
    highPassHz = o.getDouble("highPassHz"),
    lowPassHz = o.getDouble("lowPassHz"),
    saturation = o.getDouble("saturation"),
    pan8dEnabled = o.getBoolean("pan8dEnabled"),
    pan8dRateHz = o.getDouble("pan8dRateHz"),
    ambienceId = o.text("ambienceId"),
    secondAmbienceId = o.text("secondAmbienceId"),
    wowFlutter = o.optDouble("wowFlutter", 0.0),
    tapeHiss = o.optDouble("tapeHiss", 0.0),
    rainLevel = o.optDouble("rainLevel", 0.0),
    stormLevel = o.optDouble("stormLevel", 0.0),
)
