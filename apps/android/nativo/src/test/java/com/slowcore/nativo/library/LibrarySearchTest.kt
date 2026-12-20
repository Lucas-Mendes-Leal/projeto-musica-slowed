package com.slowcore.nativo.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySearchTest {
    private fun track(title: String, artist: String = "Banda") = LibraryTrack(title, title, artist, 60, "/m/$title.mp3", null)
    private fun found(query: String, track: LibraryTrack) = LibrarySearch.Query(query).matches(track)

    @Test
    fun ignoresAccentsAndCase() {
        val song = track("Canção do AÇAÍ", "Ñandú")
        listOf("cancao", "CANÇÃO", "açai", "nandu", "cancão do").forEach { assertTrue(it, found(it, song)) }
        // o mesmo acento escrito de outro jeito: letra + til, como em nomes de arquivo do Mac
        assertTrue(found("canção", track("Canc\u0327a\u0303o")))
        assertFalse(found("cansao", song))
    }

    @Test
    fun wordsMayComeInAnyOrderButAllMustAppear() {
        val song = track("A lenta", "Banda 1")
        assertTrue(found("  banda   lenta ", song))
        assertFalse(found("banda rapida", song))
        assertTrue(found("夜に", track("夜に駆ける")))
    }

    @Test
    fun blankSearchIsEmptyAndMatchesEverything() {
        val query = LibrarySearch.Query("   ")
        assertTrue(query.isEmpty)
        assertTrue(query.matches(track("A")))
    }

    @Test
    fun playlistIsFoundByNameOrBySong() {
        val playlist = LibraryPlaylist("p", "Manhãs", "#8B5CF6", "", listOf(track("Canção")), emptyList())
        assertTrue(LibrarySearch.Query("manhas").matches(playlist))
        assertTrue(LibrarySearch.Query("cancao").matches(playlist))
        assertFalse(LibrarySearch.Query("noite").matches(playlist))
    }

    @Test
    fun downloadNameIsAValidFileName() {
        assertEquals("AC-DC Ao vivo.mp3", LibraryFormat.downloadName("AC-DC: Ao/vivo?", "MP3"))
        assertEquals("Canção #3 100%.m4a", LibraryFormat.downloadName("Canção #3 100%", ""))
        assertEquals("Música.opus", LibraryFormat.downloadName(" ... ", "opus"))
        val long = LibraryFormat.downloadName("a".repeat(99) + "🎵🎵", "m4a")
        assertEquals("a".repeat(99) + ".m4a", long) // não corta um emoji no meio
    }
}
