package com.slowcore.nativo.library

import com.slowcore.core.presets.CustomPreset
import com.slowcore.core.presets.PresetCatalog
import com.slowcore.nativo.playback.CustomPresetJson
import java.io.File
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** N5.3d: os arquivos de presets da extensão abrem aqui, e os daqui têm os mesmos campos e valores dos dela. */
class PresetFileTest {
    private val schemaDir = File(System.getProperty("slowcore.schemaDir") ?: "../../../packages/audio-presets/schema")
    private val cases = JSONArray(File(schemaDir, "preset-file-cases.json").readText()).let { a -> (0 until a.length()).map(a::getJSONObject) }

    private var stored = ""
    private val saved = SavedPresets({ stored }, { stored = it; true })

    private fun problem(text: String): String = runCatching { CustomPresetJson.readFile(text) }.exceptionOrNull()?.let { (it as CustomPresetJson.FileException).message }.orEmpty()

    /** Aceita e recusa os mesmos arquivos que o pacote, com os mesmos presets. */
    @Test
    fun readsWhatTheExtensionReads() {
        assertEquals(23, cases.size)
        for (c in cases) {
            val name = c.getString("name")
            val expected = c.optJSONArray("presets")
            val read = runCatching { CustomPresetJson.readFile(c.getString("text")) }
            if (expected == null) {
                assertTrue("$name: ${read.getOrNull()}", read.exceptionOrNull() is CustomPresetJson.FileException)
            } else {
                assertEquals(name, CustomPresetJson.readList(expected.toString()), read.getOrThrow())
            }
        }
    }

    @Test
    fun writesTheSameFile() {
        val original = cases.first().getString("text")
        val written = JSONObject(CustomPresetJson.writeFile(CustomPresetJson.readFile(original), Instant.parse("2026-12-20T12:00:00Z")))
        // a extensão guarda de onde veio a mistura; o app só o som
        val expected = JSONObject(original)
        val presets = expected.getJSONArray("presets")
        for (i in 0 until presets.length()) presets.getJSONObject(i).getJSONObject("settings").run { remove("ambienceId"); remove("secondAmbienceId") }
        assertEquals(plain(expected), plain(written))
    }

    /** Para comparar sem a ordem dos campos e sem diferenciar 1 de 1.0. */
    private fun plain(value: Any): Any = when (value) {
        is JSONObject -> value.keys().asSequence().associateWith { plain(value.get(it)) }.toSortedMap()
        is JSONArray -> (0 until value.length()).map { plain(value.get(it)) }
        is Number -> value.toDouble()
        else -> value
    }

    @Test
    fun saysWhatIsWrong() {
        val good = cases.first().getString("text")
        assertEquals("", problem("\uFEFF$good"))
        assertEquals("O arquivo está vazio.", problem(" "))
        assertEquals("Este não é um arquivo de presets do SlowCore.", problem("ID3"))
        assertEquals("Este não é um arquivo de presets do SlowCore.", problem("""{"app":"outro"}"""))
        assertTrue(problem(JSONObject(good).put("schemaVersion", 2).toString()).contains("outra versão"))
        assertEquals("O arquivo não tem nenhum preset.", problem(JSONObject(good).put("presets", JSONArray()).toString()))
        assertTrue(problem(cases.first { it.getString("name") == "sem nome" }.getString("text")).startsWith("O preset 2 do arquivo"))
    }

    @Test
    fun joinsTheSavedOnes() {
        val slow = PresetCatalog.byId("slowed-reverb")!!.settings
        val a = saved.save(null, "A", CustomPreset.SLOWED, slow)
        val b = saved.save(null, "B", CustomPreset.SLOWED, slow)
        val newer = a.copy(name = "A novo", settings = slow.copy(speed = 0.7, ambienceId = "rain"))
        val c = b.copy(id = "custom-c", name = "C")
        assertEquals(1, saved.merge(listOf(c, newer)))
        assertEquals("o trocado fica no lugar dele", listOf("A novo", "B", "C"), saved.list().map { it.name })
        assertEquals(CustomPreset.pure(slow.copy(speed = 0.7)), saved.list().first().settings)
        val before = stored
        val many = (1..SavedPresets.MAX_PRESETS).map { c.copy(id = "custom-$it") }
        assertTrue(runCatching { saved.merge(many) }.exceptionOrNull() is CustomPresetJson.FileException)
        assertEquals("cheio: nada muda", before, stored)
    }

    @Test
    fun notices() {
        assertEquals("1 preset aberto.", LibraryFormat.presetsOpened(1, 0))
        assertEquals("1 preset aberto, no lugar do que você já tinha.", LibraryFormat.presetsOpened(1, 1))
        assertEquals("3 presets abertos; 1 trocou o que você já tinha.", LibraryFormat.presetsOpened(3, 1))
        assertEquals("3 presets abertos; 2 trocaram os que você já tinha.", LibraryFormat.presetsOpened(3, 2))
        assertEquals("2 presets salvos em Downloads: a.json", LibraryFormat.presetsSaved(2, "Downloads", "a.json"))
    }
}
