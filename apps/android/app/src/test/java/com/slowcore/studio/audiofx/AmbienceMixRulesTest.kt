package com.slowcore.studio.audiofx

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Etapa 8.0: as regras da Bolha em Kotlin batem com o pacote audio-presets (fonte única),
 * conferidas contra packages/audio-presets/schema/bubble-ambience-mixes.json.
 */
class AmbienceMixRulesTest {

    private val catalog: List<NativePresetSettings> by lazy {
        val file = File("src/main/assets/${PresetCatalog.ASSET_NAME}")
        assertTrue("Gere o catálogo com `npm run build:android-assets` antes dos testes", file.exists())
        PresetCatalog.parse(file.readText())
    }

    private val rules: JSONObject by lazy {
        val file = File("../../../packages/audio-presets/schema/bubble-ambience-mixes.json")
        assertTrue("Arquivo de paridade não encontrado: ${file.absolutePath}", file.exists())
        JSONObject(file.readText())
    }

    private val shortLabel: (String) -> String = { id -> catalog.first { it.id == id }.shortLabel }

    @Test
    fun groupsAndOrderMatchTheSharedPackage() {
        val order = rules.getJSONArray("groupOrder")
        assertEquals((0 until order.length()).map { order.getString(it) }, AmbienceMixRules.GROUP_ORDER)
        val groups = rules.getJSONObject("groups")
        // keys() existe também no org.json do android.jar (o Kotlin 2.2 compila contra ele)
        val groupIds = groups.keys().asSequence().toSet()
        assertEquals(groupIds, AmbienceMixRules.GROUPS.keys)
        for (id in groupIds) {
            assertEquals(id, groups.getString(id), AmbienceMixRules.groupOf(id))
        }
    }

    @Test
    fun everyPairHasTheSameAnswerReasonAndOrder() {
        val pairs = rules.getJSONArray("pairs")
        assertEquals(66, pairs.length())
        var allowed = 0
        for (i in 0 until pairs.length()) {
            val pair = pairs.getJSONObject(i)
            val a = pair.getString("a")
            val b = pair.getString("b")
            val result = AmbienceMixRules.canCombine(a, b, shortLabel)
            assertEquals("$a + $b", pair.getBoolean("ok"), result.ok)
            if (result.ok) allowed++ else assertEquals("$a + $b", pair.getString("reason"), result.reason)
            val ordered = pair.getJSONArray("ordered")
            assertEquals(ordered.getString(0) to ordered.getString(1), AmbienceMixRules.order(a, b))
            if (AmbienceMixRules.groupOf(a) != AmbienceMixRules.groupOf(b)) {
                assertEquals(ordered.getString(0) to ordered.getString(1), AmbienceMixRules.order(b, a))
            }
        }
        assertEquals(51, allowed)
    }

    @Test
    fun everyChipTapMatchesTheSharedRule() {
        val toggles = rules.getJSONArray("toggles")
        assertEquals((1 + 12 + 51) * 12, toggles.length())
        for (i in 0 until toggles.length()) {
            val case = toggles.getJSONObject(i)
            val selectedJson = case.getJSONArray("selected")
            val selected = (0 until selectedJson.length()).map { selectedJson.getString(it) }
            val tap = case.getString("tap")
            val result = AmbienceMixRules.toggle(selected, tap, shortLabel)
            val name = "$selected + $tap"
            assertEquals(name, case.getBoolean("ok"), result.ok)
            if (result.ok) {
                val ids = case.getJSONArray("ids")
                assertEquals(name, (0 until ids.length()).map { ids.getString(it) }, result.ids)
            } else {
                assertEquals(name, case.getString("reason"), result.reason)
                assertEquals(name, selected, result.ids)
            }
            val status = AmbienceMixRules.chipStatus(selected, tap, shortLabel)
            assertEquals(name, tap in selected, status.active)
            assertEquals(name, !case.getBoolean("ok"), status.disabled)
        }
    }

    @Test
    fun everyBubbleMixMatchesTheSharedPackage() {
        val mixes = rules.getJSONArray("mixes")
        assertEquals(12 + 51, mixes.length())
        for (i in 0 until mixes.length()) {
            val entry = mixes.getJSONObject(i)
            val first = entry.getString("ambienceId")
            val second = if (entry.isNull("secondAmbienceId")) null else entry.getString("secondAmbienceId")
            val expected = entry.getJSONObject("settings")
            // a ordem dos toques não importa
            for (mix in listOfNotNull(
                AmbienceMixRules.mixForBubble(first, second, catalog),
                second?.let { AmbienceMixRules.mixForBubble(it, first, catalog) },
            )) {
                val name = entry.getString("label")
                fun num(key: String, actual: Float) =
                    assertEquals("$name $key", expected.getDouble(key).toFloat(), actual, 1e-3f)
                num("speed", mix.speed)
                num("pitchSemitones", mix.pitchSemitones)
                num("reverbWet", mix.reverbWet)
                num("bassBoostDb", mix.bassBoostDb)
                num("midGainDb", mix.midGainDb)
                num("trebleGainDb", mix.trebleGainDb)
                num("highPassHz", mix.highPassHz)
                num("lowPassHz", mix.lowPassHz)
                num("saturation", mix.saturation)
                assertEquals("$name reverbRoom", expected.getString("reverbRoom"), mix.reverbRoom)
                assertEquals("$name 8D", expected.getBoolean("pan8dEnabled"), mix.pan8dEnabled)
                assertEquals("$name tom", expected.getBoolean("preservePitch"), mix.preservePitch)
                assertEquals("$name nome", name, AmbienceMixRules.label(first, second, catalog))
            }
        }
    }

    @Test
    fun blockedPairKeepsOnlyTheFirstAndMixStaysSafeInTheNativeMapper() {
        val blocked = AmbienceMixRules.mixForBubble("vintage-radio", "bass-boost", catalog)
        assertEquals("vintage-radio", blocked.id)

        val mix = AmbienceMixRules.mixForBubble("rain", "bass-boost", catalog)
        assertEquals("bass-boost+rain", mix.id)
        assertEquals("Bass Boosted + Chuva", mix.label)
        val plan = AudioEffectPresetMapper.map(mix)
        assertTrue(plan.active)
        assertFalse("sem velocidade sobre outros apps", plan.ignoresSpeed)
        assertTrue(plan.bandGainsDb.all { it <= AudioEffectPresetMapper.MAX_BAND_GAIN_DB })
        assertTrue(plan.fallbackBandGainsDb.all { it <= 0f })
    }
}
