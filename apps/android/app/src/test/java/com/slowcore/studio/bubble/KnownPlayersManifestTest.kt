package com.slowcore.studio.bubble

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Sem o `<queries>`, o Android 11+ esconde o nome dos players e a Bolha não sabe quem toca. */
class KnownPlayersManifestTest {
    @Test
    fun manifestDeclaraTodosOsPlayersConhecidos() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val queries = manifest.substringAfter("<queries>").substringBefore("</queries>")
        val declared = Regex("""<package android:name="([\w.]+)"""").findAll(queries).map { it.groupValues[1] }.toSet()
        assertEquals(KnownPlayers.packages, declared)
    }
}
