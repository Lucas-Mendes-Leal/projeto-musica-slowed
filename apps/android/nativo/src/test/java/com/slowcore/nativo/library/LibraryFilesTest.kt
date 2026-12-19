package com.slowcore.nativo.library

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryFilesTest {
    private val folder = File("/data/app/files/personal_playlist")

    @Test
    fun addressIsTheSameAsAndroids() {
        assertEquals("file:///data/app/files/personal_playlist/local_a1.mp3", LibraryFiles.uriOf("/data/app/files/personal_playlist/local_a1.mp3"))
        assertEquals("file:///m/Can%C3%A7%C3%A3o%20%231%20100%25.mp3", LibraryFiles.uriOf("/m/Canção #1 100%.mp3"))
    }

    @Test
    fun findsTheFileAgain() {
        for (name in listOf("local_a1.mp3", "Canção #1 100%.mp3", "a?b&c.m4a")) {
            assertEquals(File(folder, name), LibraryFiles.fileOf(LibraryFiles.uriOf(File(folder, name).path), folder))
        }
    }

    @Test
    fun onlyAcceptsSongsFromTheLibrary() {
        for (uri in listOf(
            "content://media/1",
            "file:///data/app/files/other/a.mp3",
            "file:///data/app/files/personal_playlist/../same-volume.json",
            "file:///data/app/files/personal_playlist/..",
            "file:///data/app/files/personal_playlist/sub/a.mp3",
            "file:///data/app/files/personal_playlist/%zz",
            "http://x/a.mp3",
            "",
        )) assertNull(uri, LibraryFiles.fileOf(uri, folder))
    }
}
