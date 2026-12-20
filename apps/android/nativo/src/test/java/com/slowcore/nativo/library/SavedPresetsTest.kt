package com.slowcore.nativo.library

import com.slowcore.core.presets.CustomPreset
import com.slowcore.core.presets.PresetCatalog
import com.slowcore.nativo.playback.CustomPresetJson
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedPresetsTest {
    private var stored = ""
    private val saved = SavedPresets({ stored }, { stored = it; true })
    private val slow = PresetCatalog.byId("slowed-reverb")!!.settings
    private val fast = PresetCatalog.byId("nightcore")!!.settings

    @Test
    fun savesChangesAndDeletes() {
        val a = saved.save(null, "  Meu lento ", CustomPreset.SLOWED, slow.copy(ambienceId = "rain"))
        val b = saved.save(null, "Rápido", CustomPreset.NIGHTCORE, fast)
        assertEquals(listOf(a, b), saved.list())
        assertEquals("Meu lento", a.name)
        assertEquals("sem as marcas de mistura", CustomPreset.pure(slow), a.settings)
        assertTrue(a.id.startsWith("custom-"))
        // alterar mantém o lugar, o id e a data
        val changed = saved.save(a.id, "Novo nome", CustomPreset.ATMOSPHERIC, fast)
        assertEquals(a.copy(name = "Novo nome", family = CustomPreset.ATMOSPHERIC, settings = CustomPreset.pure(fast)), changed)
        assertEquals(listOf(changed, b), saved.list())
        saved.delete(a.id)
        assertEquals(listOf(b), saved.list())
    }

    @Test
    fun refusesWhatCannotBeKept() {
        assertTrue(runCatching { saved.save(null, "   ", CustomPreset.SLOWED, slow) }.isFailure)
        assertEquals("", stored)
        assertEquals(CustomPreset.MAX_NAME_LENGTH, saved.save(null, "n".repeat(90), CustomPreset.SLOWED, slow).name.length)
        val full = SavedPresets({ stored }, { false })
        assertTrue("sem espaço, avisa", runCatching { full.save(null, "Outro", CustomPreset.SLOWED, slow) }.isFailure)
    }

    /** O que o app antigo guarda, e o que `sanitizeCustomPresetRecord` recusa. */
    @Test
    fun readsTheOldAppList() {
        stored = """[
            {"id":"custom-1","name":"Antigo","createdAt":"2026-07-01T10:20:30.400Z","settings":{"presetId":"custom","enabled":true,"speed":0.8,"reverbRoom":"hall","reverbWet":0.4,"ambienceId":"rain"}},
            {"id":"custom-2","name":"Categoria estranha","family":"rock","createdAt":"ontem","settings":{"speed":9}},
            {"id":" ","name":"Sem id","settings":{}},
            {"id":"custom-3","name":"","settings":{}},
            {"id":"custom-4","name":"Sem ajustes"},
            {"id":"custom-5","name":"${"n".repeat(61)}","settings":{}},
            {"id":"custom-1","name":"Repetido","settings":{}},
            7
        ]"""
        val (old, odd) = saved.list()
        assertEquals(2, saved.list().size)
        assertEquals(listOf("Antigo", null, "2026-07-01T10:20:30.400Z"), listOf(old.name, old.family, old.createdAt))
        assertEquals(CustomPreset.SLOWED, old.kind)
        assertEquals(0.8, old.settings.speed, 0.0)
        assertNull(old.settings.ambienceId)
        assertNull(odd.family)
        assertEquals("dentro dos limites", PresetCatalog.limit("speed").max, odd.settings.speed, 0.0)
        // o que sai daqui tem os mesmos campos
        val keys = JSONArray(CustomPresetJson.writeList(listOf(old.copy(family = CustomPreset.SLOWED)))).getJSONObject(0).keys().asSequence().toSet()
        assertEquals(setOf("id", "name", "family", "createdAt", "settings"), keys)
        assertEquals(old, CustomPresetJson.read(CustomPresetJson.write(old)))
        for (strange in listOf("", "{}", "nada", "[")) assertTrue(CustomPresetJson.readList(strange).isEmpty())
    }
}
