package com.slowcore.nativo.library

import com.slowcore.studio.storage.LibraryBridgeRules.Summary
import com.slowcore.studio.storage.LibraryTransfer
import org.junit.Assert.assertEquals
import org.junit.Test

class OldAppTextTest {
    private val mb = 1024L * 1024

    @Test
    fun theCardSaysWhatIsMissing() {
        assertEquals("O app antigo não tem músicas guardadas.", OldAppText.summary(Summary(0, 0, 0, 0, 0)))
        assertEquals("1 música no app antigo (1,7 MB). Ela já está aqui.", OldAppText.summary(Summary(1, mb * 17 / 10, 1, 0, 0)))
        assertEquals("60 músicas no app antigo (176 MB). Nenhuma está aqui ainda.", OldAppText.summary(Summary(60, 176 * mb, 0, 60, 176 * mb)))
        assertEquals("3 músicas no app antigo (30 MB). 1 já está aqui; 2 faltam (20 MB).", OldAppText.summary(Summary(3, 30 * mb, 1, 2, 20 * mb)))
    }

    @Test
    fun aBigLibraryIsShownInGigas() {
        assertEquals("999 MB", megas(999 * mb))
        assertEquals("1,0 GB", megas(1035 * mb))
    }

    @Test
    fun theProgressNeverPassesTheLastSong() {
        assertEquals("Lendo o app antigo…", OldAppText.progress(null))
        assertEquals("Copiando a música 12 de 60 · 35 MB de 176 MB", OldAppText.progress(LibraryTransfer.Progress(11, 60, 35 * mb, 176 * mb)))
        assertEquals("Copiando a música 60 de 60 · 176 MB de 176 MB", OldAppText.progress(LibraryTransfer.Progress(60, 60, 176 * mb, 176 * mb)))
    }

    @Test
    fun theEndTellsWhatCameAndWhatDidNot() {
        val merged = " Playlists, presets, letras, rádios e histórico juntados com os daqui."
        assertEquals("60 músicas copiadas.$merged", OldAppText.finished(LibraryTransfer.Result(copied = 60)))
        assertEquals("Nenhuma música nova.$merged", OldAppText.finished(LibraryTransfer.Result(alreadyHere = 60)))
        assertEquals(
            "1 música copiada.$merged 1 ficou sem capa. 2 não vieram: toque de novo para tentar.",
            OldAppText.finished(LibraryTransfer.Result(copied = 1, failed = 2, missingCovers = 1)),
        )
        assertEquals("60 músicas copiadas.", OldAppText.brief(OldAppText.finished(LibraryTransfer.Result(copied = 60))))
        assertEquals("58 músicas copiadas. 2 não vieram: toque de novo para tentar.", OldAppText.brief(OldAppText.finished(LibraryTransfer.Result(copied = 58, failed = 2))))
        assertEquals("Cópia parada: nenhuma música veio ainda.", OldAppText.cancelled(0))
        assertEquals("Cópia parada: 1 música já veio. Toque em “Trazer tudo” para continuar de onde parou.", OldAppText.cancelled(1))
    }
}
