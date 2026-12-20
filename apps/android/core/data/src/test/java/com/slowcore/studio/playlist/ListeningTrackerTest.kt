package com.slowcore.studio.playlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Os mesmos casos do `playHistoryTracker.test.ts` do app antigo. */
class ListeningTrackerTest {
    private val chunks = mutableListOf<ListeningChunk>()
    private val tracker = ListeningTracker { chunks += it }
    private val plays get() = chunks.filter { it.counted }.map { it.trackId }

    private fun play(from: Int, to: Int, step: Int, duration: Double, rate: Double = 1.0) {
        for (t in from..to step step) tracker.at(true, t.toDouble(), duration, rate)
    }

    @Test
    fun countsOnceAfterThirtySecondsIgnoringJumpsAndPauses() {
        tracker.track("a")
        play(0, 9, 3, 180.0)
        tracker.at(true, 10.0, 180.0)
        tracker.at(true, 50.0, 180.0) // pulou sem avisar
        assertEquals(10.0, tracker.activeSeconds, 1e-9)
        tracker.at(false, 50.0, 180.0)
        tracker.at(true, 60.0, 180.0)
        assertEquals(10.0, tracker.activeSeconds, 1e-9)
        assertTrue(plays.isEmpty())
        play(63, 87, 3, 180.0)
        assertEquals(listOf("a"), plays)
        // a mesma música, tocada de novo
        tracker.track("a")
        assertEquals(0.0, tracker.activeSeconds, 0.0)
        play(0, 33, 3, 180.0)
        assertEquals(listOf("a", "a"), plays)
    }

    @Test
    fun shortSongsCountAtHalf() {
        tracker.track(null)
        play(0, 40, 4, 40.0)
        assertTrue(chunks.isEmpty())
        tracker.track("curta")
        play(0, 16, 4, 40.0)
        assertTrue(plays.isEmpty())
        tracker.at(true, 20.0, 40.0)
        assertEquals(listOf("curta"), plays)
    }

    @Test
    fun keepsTheRealTimeOfEachEffect() {
        tracker.track("a")
        tracker.effect("slowed-reverb", "Slowed + Reverb")
        play(0, 12, 4, 240.0, 0.8)
        assertEquals(listOf(ListeningChunk("a", "slowed-reverb", "Slowed + Reverb", 15, false)), chunks)
        tracker.at(true, 132.0, 240.0, 0.8)
        tracker.at(true, 40.0, 240.0, 0.8) // voltou no trecho
        assertEquals(1, chunks.size)
        play(43, 70, 3, 240.0, 0.8)
        assertEquals(listOf("a"), plays)
        tracker.effect("nightcore", "Nightcore") // o resto fica com o efeito de antes
        // 12 s e 30 s de música a 0,8x
        assertEquals(52.0, chunks.filter { it.effectId == "slowed-reverb" }.sumOf { it.seconds }.toDouble(), 1.0)
        play(73, 85, 3, 240.0, 1.25)
        tracker.at(false, 85.0, 240.0, 1.25)
        assertEquals(12, chunks.filter { it.effectId == "nightcore" }.sumOf { it.seconds })
        val before = chunks.size
        tracker.flush()
        tracker.flush()
        assertEquals(before, chunks.size)
    }

    @Test
    fun aJumpCountsOnlyWhatWasHeardBeforeIt() {
        tracker.track("a")
        tracker.at(true, 0.0, 180.0)
        tracker.at(true, 4.0, 180.0)
        tracker.jump(7.0) // perto: sem o aviso, os 3 s pulados contariam
        tracker.at(true, 8.0, 180.0)
        assertEquals(5.0, tracker.activeSeconds, 1e-9)
    }
}
