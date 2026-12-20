package com.slowcore.nativo.export

import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TempCleanupTest {
    private val now = TimeUnit.DAYS.toMillis(400)
    private val dir: File = Files.createTempDirectory("limpeza").toFile()

    private fun file(name: String, ageMs: Long) = File(dir, name).apply {
        writeText("x")
        setLastModified(now - ageMs)
    }

    @Test
    fun keepsTheRecentOnesAndDropsTheOld() {
        val old = file("velha.jpg", TimeUnit.DAYS.toMillis(31))
        val fresh = file("nova.jpg", TimeUnit.DAYS.toMillis(2))
        val stuck = file("meio.jpg.part", TimeUnit.MINUTES.toMillis(11))
        val writing = file("agora.jpg.part", TimeUnit.MINUTES.toMillis(1))
        assertEquals(2, TempCleanup.folder(dir, now, TimeUnit.DAYS.toMillis(30), keep = 10))
        assertFalse(old.exists())
        assertFalse(stuck.exists())
        assertTrue(fresh.exists())
        assertTrue(writing.exists())
    }

    @Test
    fun keepsOnlyTheNewestWhenThereAreTooMany() {
        val names = (1..5).map { file("capa$it.jpg", TimeUnit.HOURS.toMillis(it.toLong())).name }
        assertEquals(2, TempCleanup.folder(dir, now, TimeUnit.DAYS.toMillis(30), keep = 3))
        assertEquals(names.take(3).toSet(), dir.list()!!.toSet())
    }

    @Test
    fun anExportThatIsStillWritingStays() {
        val running = file("export.tmp", TimeUnit.MINUTES.toMillis(2))
        assertEquals(0, TempCleanup.olderThan(running, now, TimeUnit.MINUTES.toMillis(10)))
        running.setLastModified(now - TimeUnit.MINUTES.toMillis(15))
        assertEquals(1, TempCleanup.olderThan(running, now, TimeUnit.MINUTES.toMillis(10)))
        assertEquals(0, TempCleanup.folder(File(dir, "nao-existe"), now, 1, 1))
    }
}
