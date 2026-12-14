package com.slowcore.studio.playlist

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SafeJsonFileTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun writeJsonArrayAtomicallyCreatesBackupAndRecoversWhenPrimaryCorrupted() {
        val dir = tempFolder.newFolder("safe_json")
        val target = File(dir, "sample.json")
        val safe = SafeJsonFile(target)

        // Sem arquivo inicial: readOrDefault devolve default e marca recovered=false
        var recoveredFlag = true
        val initial = safe.readOrDefault(listOf("vazio"), onRecovered = { recoveredFlag = it }) { raw ->
            SafeJsonFile.parseJsonArrayItems(raw) { it.optString("id").takeIf(String::isNotBlank) }
        }
        assertEquals(listOf("vazio"), initial)
        assertFalse(recoveredFlag)

        // Primeira e segunda gravações geram .json + .bak
        safe.writeJsonArrayAtomically(listOf(JSONObject().put("id", "a")), indentSpaces = 2)
        assertTrue(target.isFile)
        assertFalse(safe.backupFile.exists())

        safe.writeJsonArrayAtomically(listOf(JSONObject().put("id", "b")), indentSpaces = 2)
        assertTrue(safe.backupFile.isFile)
        assertTrue(safe.backupFile.readText().contains("\"a\""))

        // Corrompe arquivo principal: readOrDefault recupera do .bak ("a") e conserta o principal
        target.writeText("{truncado_sem_fecha", Charsets.UTF_8)
        val restored = safe.readOrDefault(emptyList(), onRecovered = { recoveredFlag = it }) { raw ->
            SafeJsonFile.parseJsonArrayItems(raw) { it.optString("id").takeIf(String::isNotBlank) }
        }
        assertEquals(listOf("a"), restored)
        assertTrue(recoveredFlag)
        assertTrue(target.readText().contains("\"a\""))

        // Se arquivo estiver corrompido ANTES de gravar, arquiva em .corrupt sem apagar .bak anterior
        target.writeText("{{{invalido", Charsets.UTF_8)
        safe.writeJsonArrayAtomically(listOf(JSONObject().put("id", "c")))
        assertTrue(safe.corruptArchiveFile.isFile)
        assertEquals("{{{invalido", safe.corruptArchiveFile.readText(Charsets.UTF_8))
        assertTrue(safe.backupFile.readText(Charsets.UTF_8).contains("\"a\""))

        // deleteAll remove principal, .bak e .corrupt
        assertTrue(safe.deleteAll())
        assertFalse(safe.file.exists())
        assertFalse(safe.backupFile.exists())
        assertFalse(safe.corruptArchiveFile.exists())
    }

    @Test
    fun defensiveJsonParsersFilterInvalidEntriesAndRespectBounds() {
        assertNull(SafeJsonFile.parseJsonArrayItems("") { it })
        assertNull(SafeJsonFile.parseJsonArrayItems("""{"not":"array"}""") { it })
        assertNull(SafeJsonFile.parseJsonArrayItems("{lixo") { it })

        val parsed = SafeJsonFile.parseJsonArrayItems(
            """[{"id":"ok1"},"ignorar_string",{"id":""},{"id":"ok2"}]""",
        ) { obj -> obj.optString("id", "").takeIf(String::isNotBlank) }
        assertEquals(listOf("ok1", "ok2"), parsed)

        assertNull(SafeJsonFile.parseJsonObjectOrNull(""))
        assertNull(SafeJsonFile.parseJsonObjectOrNull("""["array"]"""))
        assertNull(SafeJsonFile.parseJsonObjectOrNull("""{"k":"123456"}""", maxChars = 8))
        val obj = SafeJsonFile.parseJsonObjectOrNull("""  {"k":"ok"}  """, maxChars = 64)
        assertNotNull(obj)
        assertEquals("ok", obj!!.optString("k"))
    }
}
