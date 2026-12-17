package com.slowcore.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Os mesmos casos de `apps/extension/tests/shared/loopRange.test.ts`, para o app nativo (N4.1c). */
class LoopRangeTest {
    @Test
    fun normalizeSwapsClampsAndKeepsOneSecond() {
        assertEquals(LoopSection(10.0, 30.0), LoopRange.normalizeSection(30.0, 10.0, 200.0))
        assertEquals(LoopSection(0.0, 5.0), LoopRange.normalizeSection(-3.0, 5.0, 200.0))
        assertEquals(LoopSection(190.0, 200.0), LoopRange.normalizeSection(190.0, 250.0, 200.0))
        assertEquals(LoopSection(10.0, 11.0), LoopRange.normalizeSection(10.0, 10.2, 200.0))
        assertEquals(LoopSection(199.0, 200.0), LoopRange.normalizeSection(199.8, 200.0, 200.0))
        assertEquals(LoopSection(1.235, 3.0), LoopRange.normalizeSection(1.23456, 3.0))
        assertNull(LoopRange.normalizeSection(Double.NaN, 3.0))
        assertNull(LoopRange.normalizeSection(0.0, 0.5, 0.5))
    }

    @Test
    fun jumpsBackAtTheEndOfTheSection() {
        val s = LoopSection(10.0, 30.0)
        assertFalse(LoopRange.shouldJumpToSectionStart(29.9, s))
        assertTrue(LoopRange.shouldJumpToSectionStart(29.96, s))
        assertTrue(LoopRange.shouldJumpToSectionStart(45.0, s))
        assertFalse(LoopRange.shouldJumpToSectionStart(45.0, null))
        assertTrue(LoopRange.isOutsideSection(5.0, s))
        assertFalse(LoopRange.isOutsideSection(15.0, s))
        assertTrue(LoopRange.isOutsideSection(31.0, s))
    }

    @Test
    fun markingStartAndEnd() {
        val a = LoopRange.applyLoopPoint(LoopState.EMPTY, LoopPoint.START, 10.0, 200.0)
        assertEquals(LoopSection(10.0, 200.0), a.section)
        assertFalse("marcar só o início não liga", a.sectionActive)
        val b = LoopRange.applyLoopPoint(a, LoopPoint.END, 30.0, 200.0)
        assertEquals(LoopSection(10.0, 30.0), b.section)
        assertTrue("marcar o fim liga a repetição", b.sectionActive)
        // fim sem início usa o começo da música
        assertEquals(LoopSection(0.0, 20.0), LoopRange.applyLoopPoint(LoopState.EMPTY, LoopPoint.END, 20.0, 200.0).section)
        // novo início depois do fim antigo leva o fim para o final da música
        assertEquals(LoopSection(40.0, 200.0), LoopRange.applyLoopPoint(b, LoopPoint.START, 40.0, 200.0).section)
        assertEquals(b, LoopRange.applyLoopPoint(b, LoopPoint.END, Double.NaN, 200.0))
    }

    @Test
    fun engagedAndSummaries() {
        assertFalse(LoopState.EMPTY.engaged)
        assertTrue(LoopState(repeatTrack = true).engaged)
        val marked = LoopState(section = LoopSection(10.0, 30.0))
        assertFalse(marked.engaged)
        assertNull(marked.activeSection)
        assertTrue(marked.copy(sectionActive = true).engaged)
        assertEquals("Escolher", LoopRange.formatSectionSummary(LoopState.EMPTY))
        assertEquals("0:10–0:30 · desligado", LoopRange.formatSectionSummary(marked))
        assertEquals("0:10–0:30 · ligado", LoopRange.formatSectionSummary(marked.copy(sectionActive = true)))
        assertEquals("1:05", LoopRange.formatClock(65.4))
        assertEquals("1:02:05", LoopRange.formatClock(3725.0))
        assertEquals("0:00", LoopRange.formatClock(Double.NaN))
    }
}
