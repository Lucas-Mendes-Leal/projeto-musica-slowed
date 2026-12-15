package com.slowcore.studio

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LetrasLyricsPickerTest {

    @Test
    fun buildsTheSiteSearchUrl() {
        assertEquals(
            "https://www.letras.mus.br/?q=Can%C3%A7%C3%A3o%20Inventada%20Banda%20Falsa",
            LetrasLyricsPicker.searchUrl("Canção Inventada", " Banda Falsa "),
        )
        assertEquals("https://www.letras.mus.br/", LetrasLyricsPicker.searchUrl(" ", ""))
    }

    @Test
    fun opensOnlyLetrasPagesOverHttps() {
        assertTrue(LetrasLyricsPicker.isAllowedUrl("https://www.letras.mus.br/banda-falsa/cancao-inventada/"))
        assertTrue(LetrasLyricsPicker.isAllowedUrl("https://m.letras.mus.br/"))
        assertFalse(LetrasLyricsPicker.isAllowedUrl("http://www.letras.mus.br/"))
        assertFalse(LetrasLyricsPicker.isAllowedUrl("https://letras.mus.br.exemplo.com/"))
        assertFalse(LetrasLyricsPicker.isAllowedUrl("https://anuncio.exemplo.com/?u=letras.mus.br"))
        assertFalse(LetrasLyricsPicker.isAllowedUrl(null))
    }

    @Test
    fun enablesTheButtonOnlyOnSongPages() {
        assertTrue(LetrasLyricsPicker.isSongPage("https://www.letras.mus.br/banda-falsa/cancao-inventada/"))
        assertTrue(LetrasLyricsPicker.isSongPage("https://www.letras.mus.br/banda-falsa/123456/"))
        assertFalse(LetrasLyricsPicker.isSongPage("https://www.letras.mus.br/?q=cancao"))
        assertFalse(LetrasLyricsPicker.isSongPage("https://www.letras.mus.br/banda-falsa/"))
    }

    @Test
    fun readsTheJsonStringReturnedByThePage() {
        val inner = JSONObject()
            .put("title", "Canção Inventada")
            .put("artist", "Banda Falsa")
            .put("text", "  primeiro verso \r\n segundo verso\n\n\n\nrefrão de teste  ")
            .toString()
        val raw = JSONObject.quote(inner)
        val picked = LetrasLyricsPicker.parseExtractResult(raw, "https://www.letras.mus.br/banda-falsa/cancao-inventada/")!!
        assertEquals("Canção Inventada", picked.title)
        assertEquals("Banda Falsa", picked.artist)
        assertEquals("primeiro verso\nsegundo verso\n\nrefrão de teste", picked.text)
    }

    @Test
    fun ignoresPagesWithoutLyrics() {
        assertNull(LetrasLyricsPicker.parseExtractResult("null", "https://www.letras.mus.br/a/b/"))
        assertNull(LetrasLyricsPicker.parseExtractResult(null, "https://www.letras.mus.br/a/b/"))
        val empty = JSONObject.quote(JSONObject().put("title", "x").put("text", "  ").toString())
        assertNull(LetrasLyricsPicker.parseExtractResult(empty, "https://www.letras.mus.br/a/b/"))
    }
}
