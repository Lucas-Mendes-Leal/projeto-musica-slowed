package com.slowcore.studio.storage

import com.slowcore.studio.playlist.PersonalPlaylistStore
import com.slowcore.studio.playlist.PersonalPlaylistTrack
import java.io.File
import java.io.InputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LibraryTransferTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var oldDir: File
    private lateinit var newDir: File
    private lateinit var old: PersonalPlaylistStore
    private lateinit var mine: PersonalPlaylistStore

    @Before
    fun setUp() {
        oldDir = temp.newFolder("antigo")
        newDir = temp.newFolder("novo")
        old = PersonalPlaylistStore(oldDir)
        mine = PersonalPlaylistStore(newDir)
    }

    private fun add(store: PersonalPlaylistStore, dir: File, id: String, file: String = "$id.m4a", size: Int = 200_000, cover: Boolean = true) {
        File(dir, file).writeBytes(ByteArray(size) { (it + id.hashCode()).toByte() })
        if (cover) File(dir, "$id.jpg").writeText("capa $id")
        store.addOrUpdate(
            PersonalPlaylistTrack(
                id = id, title = "Música $id", author = "Canal", durationSeconds = 60, sourceUrl = "", videoId = "", fileName = file,
                mimeType = "audio/mp4", sizeBytes = size.toLong(), addedAtMs = 7L, thumbnailFileName = if (cover) "$id.jpg" else "", contentHash = "hash$id",
            ),
        )
    }

    private fun fromOld(name: String): InputStream? = File(oldDir, name).takeIf { it.isFile }?.inputStream()

    private fun transfer(open: (String) -> InputStream? = ::fromOld) = LibraryTransfer(mine, newDir, open)

    private fun leftovers() = newDir.listFiles().orEmpty().filter { it.name.startsWith("tmp_") }

    @Test
    fun everySongAndCoverArrivesInTheSameOrder() {
        listOf("a", "b", "c").forEach { add(old, oldDir, it) }
        val seen = mutableListOf<LibraryTransfer.Progress>()
        assertEquals(LibraryTransfer.Result(copied = 3), transfer().copy(old.list(), onProgress = seen::add))
        assertEquals(old.list(), mine.list())
        for (file in listOf("a.m4a", "b.m4a", "c.m4a", "a.jpg")) assertArrayEquals(File(oldDir, file).readBytes(), File(newDir, file).readBytes())
        assertEquals(LibraryTransfer.Progress(3, 3, 600_000, 600_000), seen.last())
        assertTrue(seen.zipWithNext().all { (x, y) -> x.bytes <= y.bytes })
        assertEquals("trazer de novo não duplica", LibraryTransfer.Result(alreadyHere = 3), transfer().copy(old.list()))
        assertEquals(3, mine.list().size)
    }

    @Test
    fun cancellingKeepsWholeSongsAndTheNextTryBringsTheRest() {
        listOf("a", "b", "c").forEach { add(old, oldDir, it) }
        var stop = false
        val first = transfer().copy(old.list(), { stop }) { if (it.done == 1 && it.bytes > 200_000) stop = true }
        assertEquals(LibraryTransfer.Result(copied = 1, cancelled = true), first)
        assertEquals(listOf("a"), mine.list().map { it.id })
        assertFalse(File(newDir, "b.m4a").exists())
        assertTrue(leftovers().isEmpty())
        assertEquals(LibraryTransfer.Result(copied = 2, alreadyHere = 1), transfer().copy(old.list()))
        assertEquals(listOf("a", "b", "c"), mine.list().map { it.id })
    }

    @Test
    fun aBrokenFileIsSkippedAndNothingHalfDoneStays() {
        listOf("a", "b", "c").forEach { add(old, oldDir, it) }
        val list = old.list()
        val result = transfer { name -> if (name == "b.m4a") ByteArray(10).inputStream() else if (name == "c.jpg") null else fromOld(name) }.copy(list)
        assertEquals(LibraryTransfer.Result(copied = 2, failed = 1, missingCovers = 1), result)
        assertEquals(listOf("a", "c"), mine.list().map { it.id })
        assertEquals("", mine.findById("c")!!.thumbnailFileName)
        assertFalse(File(newDir, "b.m4a").exists())
        assertTrue(leftovers().isEmpty())
    }

    @Test
    fun aSongFromHereWithTheSameFileNameIsNotOverwritten() {
        add(mine, newDir, "z", file = "igual.m4a", size = 50, cover = false)
        val before = File(newDir, "igual.m4a").readBytes()
        add(old, oldDir, "a", file = "igual.m4a")
        File(newDir, "tmp_bridge_velho.m4a").writeText("sobra")
        assertEquals(1, transfer().copy(old.list()).copied)
        assertArrayEquals(before, File(newDir, "igual.m4a").readBytes())
        assertEquals("igual_2.m4a", mine.findById("a")!!.fileName)
        assertTrue(leftovers().isEmpty())
    }
}
