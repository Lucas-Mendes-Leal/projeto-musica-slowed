package com.slowcore.nativo.lyrics

import com.slowcore.nativo.library.LibraryTrack
import com.slowcore.studio.playlist.LyricsContent
import com.slowcore.studio.playlist.LyricsCandidate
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
    fun theSongToSearchHasACleanName() {
        val inLibrary = track.copy(title = "Banda Demo - Brisa (Clipe Oficial) [slowed].mp3", author = "Canal Oficial")
        val song = LyricsLibrary.songOf(track.uri, "outro nome", "outro artista", 0, listOf(inLibrary))!!
        assertEquals(listOf("Brisa", "Banda Demo", 100, true, true), listOf(song.searchTitle, song.searchArtist, song.durationSeconds, song.speedVariant, song.fromYouTube))
        val outside = LyricsLibrary.songOf("content://musicas/1", "Brisa", "Alfa - Topic", 99_600, listOf(inLibrary))!!
        assertEquals(listOf("Brisa", "Alfa", 100, false, false), listOf(outside.searchTitle, outside.searchArtist, outside.durationSeconds, outside.speedVariant, outside.fromYouTube))
        assertEquals("(Remix)", LyricsLibrary.songOf("content://musicas/1", "(Remix)", null, 0, null)!!.searchTitle)
        assertEquals("sem autor, vale o do arquivo", "Alfa", LyricsLibrary.songOf(track.uri, "", "Alfa", 0, listOf(track))!!.searchArtist)
    }

    @Test
    fun theFoundOnesInWords() {
        val c = LyricsCandidate("1", "Brisa", "", 200, "[00:01.00]a", null, "lrclib")
        assertEquals("Artista desconhecido · 3:20 · LRCLIB", LyricsFormat.candidate(c))
        assertEquals(listOf("Com tempo", "Só texto", "Aproximada"), listOf(c, c.copy(syncedLyrics = null, plainLyrics = "a"), c.copy(source = "youtube-auto-captions")).map(LyricsFormat::kind))
    }

    @Test
    fun texts() {
        assertNull(LyricsFormat.offset(0.0))
        assertEquals("0,5 s mais cedo", LyricsFormat.offset(0.5))
        assertEquals("12,0 s mais tarde", LyricsFormat.offset(-12.0))
        assertEquals("♪", LyricsFormat.line(""))
        assertEquals("Guardada no aparelho", LyricsFormat.source("algo novo"))
    }

    @Test
    fun readsTheAnswerOfThePc() {
        fun ok(synced: String, mode: String) =
            PcAnswer.of("""{"ok":true,"result":{"mode":"$mode","syncedLyrics":$synced,"warnings":["Um aviso."," "]}}""")
        assertEquals(PcAnswer(LyricsContent("[00:01.00]Oi", "Oi"), "ai-aligned", "Um aviso."), ok("\"[00:01.00]Oi\\n\"", "aligned"))
        assertEquals("ai-transcribed", ok("\"[00:01.00]Oi\"", "transcribed").source)
        for (empty in listOf("\"\"", "null")) assertEquals("A IA não encontrou voz cantada nesta música.", ok(empty, "transcribed").error)
        assertEquals(PcAnswer(error = "Pareie de novo.", needsPairing = true), PcAnswer.of("""{"ok":false,"error":"Pareie de novo.","needsPairing":true}"""))
        for (broken in listOf("", "{}", "não é json", """{"ok":true}""")) assertEquals("O PC não conseguiu gerar a letra.", PcAnswer.of(broken).error)
    }
}
