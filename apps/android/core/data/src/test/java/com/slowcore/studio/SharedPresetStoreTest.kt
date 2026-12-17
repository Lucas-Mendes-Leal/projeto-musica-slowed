package com.slowcore.studio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedPresetStoreTest {

    @Test
    fun acceptsJsonArraysIncludingEmptyList() {
        assertTrue(SharedPresetStore.isAcceptableJson("[]"))
        assertTrue(SharedPresetStore.isAcceptableJson("  [ ]  "))
        assertTrue(
            SharedPresetStore.isAcceptableJson(
                """[{"id":"custom-1","name":"Meu Slowed","createdAt":"2026-01-01T00:00:00.000Z","settings":{}}]""",
            ),
        )
    }

    @Test
    fun rejectsNullObjectsTextAndOversizedPayloads() {
        assertFalse(SharedPresetStore.isAcceptableJson(null))
        assertFalse(SharedPresetStore.isAcceptableJson(""))
        assertFalse(SharedPresetStore.isAcceptableJson("""{"id":"x"}"""))
        assertFalse(SharedPresetStore.isAcceptableJson("texto qualquer"))

        val oversized = "[" + "0,".repeat(SharedPresetStore.MAX_JSON_LENGTH / 2) + "0]"
        assertFalse(SharedPresetStore.isAcceptableJson(oversized))
    }
}
