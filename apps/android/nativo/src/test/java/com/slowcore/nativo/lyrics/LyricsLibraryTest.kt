package com.slowcore.nativo.lyrics

import com.slowcore.nativo.library.LibraryTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyricsLibraryTest {
    private val track = LibraryTrack("yt-abcdefghijk", "A", "B", 100, "/pasta/a b.m4a", null)

    @Test
    fun theKeyIsTheOneOfTheOldApp() {
        assertEquals("yt-abcdefghijk", LyricsLibrary.keyOf(track.uri, listOf(track)))
        assertEquals("content://musicas/1", LyricsLibrary.keyOf("content://musicas/1", null))
        assertNull("biblioteca ainda sendo lida", LyricsLibrary.keyOf(track.uri, null))
        assertEquals("música que saiu da biblioteca", track.uri, LyricsLibrary.keyOf(track.uri, emptyList()))
        assertNull(LyricsLibrary.keyOf(null, listOf(track)))
    }

    @Test
    fun texts() {
        assertNull(LyricsFormat.offset(0.0))
        assertEquals("0,5 s mais cedo", LyricsFormat.offset(0.5))
        assertEquals("12,0 s mais tarde", LyricsFormat.offset(-12.0))
        assertEquals("♪", LyricsFormat.line(""))
        assertEquals("Guardada no aparelho", LyricsFormat.source("algo novo"))
    }
}
