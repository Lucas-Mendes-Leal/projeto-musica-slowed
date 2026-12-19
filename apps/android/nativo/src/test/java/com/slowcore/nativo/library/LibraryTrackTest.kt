package com.slowcore.nativo.library

import com.slowcore.studio.playlist.PersonalPlaylistTrack
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryTrackTest {
    private fun stored(author: String = "Banda", seconds: Int = 197, videoId: String = "", cover: String = "") = PersonalPlaylistTrack(
        id = "local-1", title = "Música", author = author, durationSeconds = seconds, sourceUrl = "", videoId = videoId,
        fileName = "local_1.mp3", mimeType = "audio/mpeg", sizeBytes = 10, addedAtMs = 0, thumbnailFileName = cover, contentHash = "ab",
    )

    private val folder = File("/musicas")

    @Test
    fun subtitleLikeTheOldApp() {
        assertEquals("Banda · 3:17", LibraryTrack.from(stored(), folder).subtitle)
        assertEquals("Arquivo do celular · 3:17", LibraryTrack.from(stored(author = " "), folder).subtitle)
        assertEquals("YouTube", LibraryTrack.from(stored(author = "", seconds = 0, videoId = "abc"), folder).subtitle)
    }

    @Test
    fun filesStayInTheLibraryFolder() {
        val track = LibraryTrack.from(stored(cover = "thumb_local_1.jpg"), folder)
        assertEquals(File(folder, "local_1.mp3").path, track.audioPath)
        assertEquals(File(folder, "thumb_local_1.jpg").path, track.coverPath)
        assertNull(LibraryTrack.from(stored(), folder).coverPath)
        assertNull(LibraryTrack.from(stored(cover = "../fora.jpg"), folder).coverPath)
    }

    @Test
    fun totalDurationLikeTheOldApp() {
        assertEquals("", LibraryFormat.totalDuration(0))
        assertEquals("1 min", LibraryFormat.totalDuration(5))
        assertEquals("3 min", LibraryFormat.totalDuration(197))
        assertEquals("60 min", LibraryFormat.totalDuration(3590))
        assertEquals("1 h", LibraryFormat.totalDuration(3600))
        assertEquals("1 h 20 min", LibraryFormat.totalDuration(4800))
        assertEquals("2 h", LibraryFormat.totalDuration(7190))
    }

    @Test
    fun summaryCountsTheSongs() {
        val track = LibraryTrack.from(stored(), folder)
        assertEquals("1 música · 3 min", LibraryFormat.summary(listOf(track)))
        assertEquals("2 músicas · 7 min", LibraryFormat.summary(listOf(track, track)))
        assertEquals("1 música", LibraryFormat.summary(listOf(track.copy(durationSeconds = 0))))
    }

    @Test
    fun importMessages() {
        assertEquals("1 música adicionada do celular.", LibraryFormat.importResult(1, 0, 0))
        assertEquals("3 músicas adicionadas do celular.", LibraryFormat.importResult(3, 0, 0))
        assertEquals("2 adicionada(s) · 1 já estava(m) no aparelho.", LibraryFormat.importResult(2, 1, 0))
        assertEquals("Esta música já está salva no aparelho.", LibraryFormat.importResult(0, 1, 0))
        assertEquals("Essas 4 músicas já estão salvas no aparelho.", LibraryFormat.importResult(0, 4, 0))
        assertEquals("3 músicas adicionadas do celular. 1 arquivo não abriu.", LibraryFormat.importResult(3, 0, 1))
        assertEquals("Não foi possível adicionar o arquivo selecionado.", LibraryFormat.importResult(0, 0, 1))
        assertEquals("Não foi possível adicionar os arquivos selecionados.", LibraryFormat.importResult(0, 0, 2))
    }
}
