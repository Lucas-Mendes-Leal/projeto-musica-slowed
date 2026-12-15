package com.slowcore.studio.playlist

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class KuGouLyricsFetcherTest {

    private fun candidate(id: String, song: String, durationMs: Long, from: String = "官方推荐歌词") =
        JSONObject()
            .put("id", id)
            .put("accesskey", "chave$id")
            .put("song", song)
            .put("singer", "Banda Falsa")
            .put("duration", durationMs)
            .put("product_from", from)

    @Test
    fun searchUsesMainArtistFirstAndDropsBrackets() {
        assertEquals(
            listOf("Banda Falsa - Canção Inventada", "Banda Falsa & Outra Banda - Canção Inventada"),
            KuGouLyricsFetcher.searchKeywords("Canção Inventada (Ao Vivo)", "Banda Falsa & Outra Banda"),
        )
        assertEquals(listOf("Banda Falsa - Canção"), KuGouLyricsFetcher.searchKeywords("Canção", "Banda Falsa"))
        assertTrue(KuGouLyricsFetcher.searchKeywords("", "Banda Falsa").isEmpty())
    }

    @Test
    fun picksSameTitleWithClosestDurationAndSkipsUserUploads() {
        val json = JSONObject().put(
            "candidates",
            JSONArray()
                .put(candidate("1", "Cancao Inventada", 199_000, from = "ugc"))
                .put(candidate("2", "Outra Música", 200_000))
                .put(candidate("3", "Canção Inventada", 205_000))
                .put(candidate("4", "Canção Inventada (Remix)", 201_000)),
        )
        assertEquals("4", KuGouLyricsFetcher.pickCandidate(json, "Canção Inventada", 200)?.id)
    }

    @Test
    fun rejectsVersionWithDifferentDuration() {
        val json = JSONObject().put("candidates", JSONArray().put(candidate("1", "Canção Inventada", 150_000)))
        assertNull(KuGouLyricsFetcher.pickCandidate(json, "Canção Inventada", 200))
        assertEquals("1", KuGouLyricsFetcher.pickCandidate(json, "Canção Inventada", 0)?.id)
    }

    @Test
    fun decodesAndRemovesTagsTitleLineAndCredits() {
        val raw = listOf(
            "[ti:Canção Inventada]",
            "[ar:Banda Falsa]",
            "[offset:0]",
            "[00:00.00]Canção Inventada - Banda Falsa",
            "[00:02.10]Letra por：Pessoa Falsa",
            "[00:04.20]Composed by: Pessoa Falsa",
            "[00:12.50]primeira linha cantada",
            "[00:15.00]segunda linha: com dois pontos",
        ).joinToString("\r\n")
        val lrc = KuGouLyricsFetcher.decodeLrc(Base64.getEncoder().encodeToString(raw.toByteArray()))!!
        assertEquals(
            "[00:12.50]primeira linha cantada\n[00:15.00]segunda linha: com dois pontos",
            KuGouLyricsFetcher.cleanLrc(lrc),
        )
    }

    @Test
    fun dropsOnlyTheTitleLineWhenThereAreNoCredits() {
        val lrc = "[00:00.00]Canção Inventada - Banda Falsa\n[00:10.00]primeira linha"
        assertEquals("[00:10.00]primeira linha", KuGouLyricsFetcher.cleanLrc(lrc))
    }

    @Test
    fun detectsCensoredWords() {
        assertTrue(KuGouLyricsFetcher.looksCensored("[00:01.00]que p***a é essa"))
        assertFalse(KuGouLyricsFetcher.looksCensored("[00:01.00]linha normal"))
    }
}
