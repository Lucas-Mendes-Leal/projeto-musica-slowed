package com.slowcore.studio.playlist

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** N5.4b: nomes limpos e escolha da letra iguais aos do app antigo. Os casos saem do `lyricsReference.test.ts`. */
class LyricsSearchTest {
    private val reference = JSONObject(File("../../../../packages/audio-reference/reference/lyrics.json").readText())

    private fun each(name: String, check: (JSONObject) -> Unit): Int {
        val cases = reference.getJSONArray(name)
        for (i in 0 until cases.length()) check(cases.getJSONObject(i))
        return cases.length()
    }

    @Test
    fun cleansTheSameNames() {
        val titles = each("titles") { c ->
            val raw = c.getString("raw")
            assertEquals(raw, LyricsSearch.Name(c.getString("title"), c.optString("artist").takeUnless { c.isNull("artist") }), LyricsSearch.cleanTitle(raw))
            assertEquals(raw, c.getBoolean("speed"), LyricsSearch.isSpeedVariant(raw))
        }
        val artists = each("artists") { c ->
            val raw = c.getString("raw")
            assertEquals(raw, c.getString("clean"), LyricsSearch.cleanArtist(raw))
            assertEquals(raw, c.getString("primary"), LyricsSearch.primaryArtist(raw))
        }
        assertTrue("$titles $artists", titles > 900 && artists > 25)
        assertEquals(LyricsSearch.Name("", null), LyricsSearch.cleanTitle(null))
    }

    @Test
    fun ranksTheSame() {
        val candidates = reference.getJSONArray("candidates").let { a ->
            LyricsSearch.parseResult(JSONObject().put("ok", true).put("candidates", a).toString()).candidates
        }
        val total = each("ranks") { c ->
            val ranked = LyricsSearch.rank(candidates, c.getString("title"), c.getString("artist"), c.getInt("duration"), c.getBoolean("speed"))
            val ids = c.getJSONArray("ids")
            assertEquals("$c", (0 until ids.length()).map { ids.getString(it) }, ranked.map { it.id })
        }
        assertTrue(total > 50)
    }

    private val one = LyricsCandidate("1", "Brisa", "Alfa", 100, "[00:01.00]a", null, "lrclib")
    private fun found(vararg c: LyricsCandidate) = LyricsSearchResult(true, c.toList())

    private fun askedArtists(retry: Boolean, artist: String, answer: (String) -> LyricsSearchResult): List<String> {
        val asked = mutableListOf<String>()
        LyricsSearch.find("Brisa", artist, 100, false, retry) { _, a -> asked += a; answer(a) }
        return asked
    }

    @Test
    fun triesOtherArtistsOnlyWhenNothingIsFound() {
        assertEquals(listOf("Alfa feat. Beta", "Alfa", ""), askedArtists(true, "Alfa feat. Beta") { found() })
        assertEquals(listOf("Alfa feat. Beta", "Alfa"), askedArtists(true, "Alfa feat. Beta") { if (it == "Alfa") found(one) else found() })
        assertEquals(listOf("Alfa", ""), askedArtists(true, "Alfa") { found() })
        assertEquals(listOf(""), askedArtists(true, "") { found() })
        assertEquals("a cadeia já tenta sozinha", listOf("Alfa"), askedArtists(false, "Alfa") { found() })
        assertEquals("sem resposta não insiste", listOf("Alfa"), askedArtists(true, "Alfa") { LyricsSearchResult(false, emptyList()) })
    }

    @Test
    fun readsTheAnswerAndStretchesSlowedSongs() {
        assertFalse(LyricsSearch.parseResult("{estragado").ok)
        val result = LyricsSearch.parseResult("""{"ok":true,"candidates":[{"id":7,"trackName":"Brisa","syncedLyrics":null,"plainLyrics":"a"},{"trackName":"Sem letra"},{"plainLyrics":"sem nome"},5]}""")
        assertEquals(listOf(LyricsCandidate("7", "Brisa", "", 0, null, "a", "lrclib")), result.candidates)
        assertTrue(LyricsSearch.toRecord(one, "k", 125, speedVariant = true).useDurationRatio)
        assertFalse(LyricsSearch.toRecord(one, "k", 125, speedVariant = false).useDurationRatio)
        assertFalse(LyricsSearch.toRecord(one, "k", 107, speedVariant = true).useDurationRatio)
        assertFalse(LyricsSearch.toRecord(one, "k", 0, speedVariant = true).useDurationRatio)
    }
}
