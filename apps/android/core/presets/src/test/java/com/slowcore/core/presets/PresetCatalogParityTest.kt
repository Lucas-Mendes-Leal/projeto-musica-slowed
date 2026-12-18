package com.slowcore.core.presets

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * N2.2: o catálogo Kotlin precisa ser igual ao pacote compartilhado, campo por campo.
 * Lê os mesmos JSON de packages/audio-presets/schema (que outro teste, no TypeScript, garante
 * iguais ao código dos presets).
 */
class PresetCatalogParityTest {
    private val schemaDir = File(System.getProperty("slowcore.schemaDir") ?: "../../../../packages/audio-presets/schema")
    private val presetsJson = JSONArray(File(schemaDir, "official-presets.json").readText())
    private val limitsJson = JSONObject(File(schemaDir, "audio-limits.json").readText())

    private fun strings(a: JSONArray) = (0 until a.length()).map { a.getString(it) }
    private fun keys(o: JSONObject) = o.keys().asSequence().toList()

    internal fun assertSettings(where: String, json: JSONObject, s: AudioSettings) {
        assertEquals(where, json.getString("presetId"), s.presetId)
        assertEquals(where, json.getBoolean("enabled"), s.enabled)
        assertEquals(where, json.getBoolean("preservePitch"), s.preservePitch)
        assertEquals(where, json.getBoolean("pan8dEnabled"), s.pan8dEnabled)
        assertEquals(where, json.getString("reverbRoom"), s.reverbRoom)
        assertEquals(where, json.optString("ambienceId", null as String?), s.ambienceId)
        assertEquals(where, json.optString("secondAmbienceId", null as String?), s.secondAmbienceId)
        val numbers = mapOf(
            "speed" to s.speed, "pitchSemitones" to s.pitchSemitones, "reverbWet" to s.reverbWet,
            "bassBoostDb" to s.bassBoostDb, "midGainDb" to s.midGainDb, "trebleGainDb" to s.trebleGainDb,
            "highPassHz" to s.highPassHz, "lowPassHz" to s.lowPassHz, "saturation" to s.saturation,
            "pan8dRateHz" to s.pan8dRateHz, "wowFlutter" to s.wowFlutter, "tapeHiss" to s.tapeHiss,
            "rainLevel" to s.rainLevel, "stormLevel" to s.stormLevel,
        )
        for ((field, value) in numbers) {
            // exato: o número do JSON e o do Kotlin são o mesmo double
            assertEquals("$where.$field", json.optDouble(field, 0.0), value, 0.0)
        }
        // nenhum campo do JSON fica sem par no Kotlin
        val known = numbers.keys + setOf("presetId", "enabled", "preservePitch", "pan8dEnabled", "reverbRoom", "ambienceId", "secondAmbienceId")
        for (k in keys(json)) assertTrue("$where: campo novo no pacote sem par no Kotlin: $k", k in known)
    }

    @Test
    fun samePresetsInTheSameOrder() {
        assertEquals(19, presetsJson.length())
        assertEquals((0 until presetsJson.length()).map { presetsJson.getJSONObject(it).getString("id") }, PresetCatalog.presets.map { it.id })
    }

    @Test
    fun everyPresetFieldMatches() {
        for (i in 0 until presetsJson.length()) {
            val j = presetsJson.getJSONObject(i)
            val p = PresetCatalog.presets[i]
            val id = j.getString("id")
            assertEquals(id, j.getString("label"), p.label)
            assertEquals(id, j.getString("shortLabel"), p.shortLabel)
            assertEquals(id, j.getString("description"), p.description)
            assertEquals(id, j.getString("family"), p.family)
            assertSettings(id, j.getJSONObject("settings"), p.settings)
            if (j.isNull("autoBpm")) {
                assertEquals(id, null, p.autoBpm)
            } else {
                val b = j.getJSONObject("autoBpm")
                val a = p.autoBpm
                assertNotNull(id, a)
                a!!
                assertEquals(id, b.getString("direction"), a.direction)
                assertEquals(id, b.getDouble("minSpeed"), a.minSpeed, 0.0)
                assertEquals(id, b.getDouble("maxSpeed"), a.maxSpeed, 0.0)
                assertEquals(id, b.getDouble("minBpm"), a.minBpm, 0.0)
                assertEquals(id, b.getDouble("idealBpm"), a.idealBpm, 0.0)
                assertEquals(id, b.getDouble("maxBpm"), a.maxBpm, 0.0)
                assertEquals(id, b.getDouble("referenceSlowBpm"), a.referenceSlowBpm, 0.0)
                assertEquals(id, b.getDouble("referenceFastBpm"), a.referenceFastBpm, 0.0)
                assertEquals(id, 8, keys(b).size)
            }
        }
    }

    @Test
    fun sameLimits() {
        val limits = limitsJson.getJSONObject("limits")
        // org.json não guarda a ordem das chaves: compara como conjunto
        assertEquals(keys(limits).toSet(), PresetCatalog.limits.keys)
        for (name in keys(limits)) {
            val l = limits.getJSONObject(name)
            val k = PresetCatalog.limit(name)
            assertEquals(name, l.getDouble("min"), k.min, 0.0)
            assertEquals(name, l.getDouble("max"), k.max, 0.0)
            if (l.has("default")) assertEquals(name, l.getDouble("default"), k.default!!, 0.0) else assertEquals(name, null, k.default)
        }
        val c = limitsJson.getJSONObject("combinationLimits")
        assertEquals(c.getDouble("maxReverbWet"), PresetCatalog.combinationLimits.maxReverbWet, 0.0)
        assertEquals(c.getDouble("maxBassBoostDb"), PresetCatalog.combinationLimits.maxBassBoostDb, 0.0)
        assertEquals(c.getDouble("maxSaturation"), PresetCatalog.combinationLimits.maxSaturation, 0.0)
        assertSettings("defaultSettings", limitsJson.getJSONObject("defaultSettings"), PresetCatalog.defaultSettings)
        assertEquals(limitsJson.getInt("schemaVersion"), PresetCatalog.schemaVersion)
    }

    @Test
    fun sameListsGroupsAndBlockedPairs() {
        assertEquals(strings(limitsJson.getJSONArray("speedPresetIds")), PresetCatalog.speedPresetIds)
        assertEquals(strings(limitsJson.getJSONArray("ambiencePresetIds")), PresetCatalog.ambiencePresetIds)
        assertEquals(strings(limitsJson.getJSONArray("ambienceGroupOrder")), PresetCatalog.ambienceGroupOrder)
        assertEquals(strings(limitsJson.getJSONArray("reverbRoomTypes")), PresetCatalog.reverbRoomTypes)
        assertEquals(strings(limitsJson.getJSONArray("presetFamilies")), PresetCatalog.presetFamilies)
        val groups = limitsJson.getJSONObject("ambienceGroups")
        assertEquals(keys(groups).toSet(), PresetCatalog.ambienceGroups.keys)
        assertEquals(PresetCatalog.ambienceGroupOrder, PresetCatalog.ambienceGroups.keys.toList())
        for (g in keys(groups)) assertEquals(g, strings(groups.getJSONArray(g)), PresetCatalog.ambienceGroups[g])
        val labels = limitsJson.getJSONObject("ambienceGroupLabels")
        assertEquals(PresetCatalog.ambienceGroupOrder.toSet(), keys(labels).toSet())
        for (g in keys(labels)) assertEquals(g, labels.getString(g), PresetCatalog.ambienceGroupLabels[g])
        val blocked = limitsJson.getJSONArray("blockedAmbiencePairs")
        assertEquals(blocked.length(), PresetCatalog.blockedAmbiencePairs.size)
        for (i in 0 until blocked.length()) {
            val b = blocked.getJSONObject(i)
            val k = PresetCatalog.blockedAmbiencePairs[i]
            assertEquals(b.getString("a"), k.a)
            assertEquals(b.getString("b"), k.b)
            assertEquals(b.getString("reason"), k.reason)
        }
    }

    @Test
    fun catalogIsConsistent() {
        // todo id de velocidade e de ambiente existe como preset, e cada ambiente está num grupo
        for (id in PresetCatalog.speedPresetIds + PresetCatalog.ambiencePresetIds) assertNotNull(id, PresetCatalog.byId(id))
        assertEquals(PresetCatalog.ambiencePresetIds.toSet(), PresetCatalog.ambienceGroups.values.flatten().toSet())
        for (p in PresetCatalog.presets) {
            val s = p.settings
            for ((field, value) in mapOf("speed" to s.speed, "reverbWet" to s.reverbWet, "bassBoostDb" to s.bassBoostDb, "lowPassHz" to s.lowPassHz)) {
                val l = PresetCatalog.limit(field)
                assertTrue("${p.id}.$field dentro do limite", value in l.min..l.max)
            }
        }
    }
}
