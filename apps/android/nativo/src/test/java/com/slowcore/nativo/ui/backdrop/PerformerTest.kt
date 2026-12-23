package com.slowcore.nativo.ui.backdrop

import com.slowcore.core.audio.SongMap
import com.slowcore.nativo.ui.backdrop.performer.Body
import com.slowcore.nativo.ui.backdrop.performer.Motion
import com.slowcore.nativo.ui.backdrop.performer.PerformerStyle
import com.slowcore.nativo.ui.backdrop.performer.Poses
import com.slowcore.nativo.ui.backdrop.performer.Rehearsals
import com.slowcore.nativo.ui.backdrop.performer.Show
import com.slowcore.studio.playlist.LyricsText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** N7.5: a coreografia do Intérprete sobre uma música inventada: calma, com ritmo, forte, calma e forte de novo. */
class PerformerTest {
    private fun song(hitStrength: Double = 0.8): SongMap {
        val seconds = 120.0
        val loud = doubleArrayOf(0.3, 0.75, 1.0, 0.35, 1.0)
        val parts = loud.mapIndexed { i, v -> SongMap.Part(i * 24.0, (i + 1) * 24.0, v, 0.3 + 0.1 * (i % 3), 3.0 + i % 2, 0.5) }
        val beats = DoubleArray(240) { it * 0.5 }
        val hits = beats.mapIndexed { i, t -> SongMap.Hit(t, if (i % 2 == 0) 0 else 1, hitStrength * loud[(t / 24).toInt()]) }
        fun curve(of: (Double) -> Double) = IntArray(1200) { (99 * of(loud[it / 240])).toInt() }
        return SongMap(seconds, 120.0, beats, hits, parts, listOf(SongMap.Drop(48.0, 0.9), SongMap.Drop(96.0, 1.0)), curve { it }, curve { it * 0.8 }, curve { 1 - it })
    }

    private fun show(style: PerformerStyle? = null, map: SongMap = song(), finish: Double = map.seconds) = Show("x", map, DoubleArray(0), style, finish)

    @Test
    fun `todo jeito enche a musica inteira com um corpo possivel`() {
        val v = DoubleArray(Motion.FRAME)
        val body = Body()
        for (style in PerformerStyle.entries) {
            val show = show(style)
            assertEquals(style, show.style)
            for (i in 0 until 1200) {
                val t = i / 10.0
                show.pose(t, v)
                show.groove(t, v, show.groove(t))
                body.place(v, 180.0, 344.0, Motion.BODY)
                assertTrue("$style aos $t s", v.all(Double::isFinite) && body.x.all(Double::isFinite) && body.y.all(Double::isFinite))
                assertTrue("$style aos $t s: pés abaixo do chão", body.y.max() < 352)
                assertTrue("$style aos $t s: fora do palco", body.x[Body.HIP] in 60.0..300.0)
            }
        }
    }

    @Test
    fun `a mesma musica tem sempre a mesma danca, e outra musica tem outra`() {
        fun moves(map: SongMap) = show(PerformerStyle.Dance, map).dance.keys.map { it.at to it.name }
        assertEquals(moves(song()), moves(song()))
        assertNotEquals(moves(song()), moves(song(hitStrength = 0.7)))
    }

    @Test
    fun `ele explode nas viradas e se contem nas partes calmas`() {
        val show = show()
        assertTrue(show.dance.peaks.any { it.at in 46.0..50.0 } && show.dance.peaks.any { it.at in 94.0..98.0 })
        assertTrue(show.energy(60.0) > show.energy(12.0) * 1.5)
        assertTrue(show.level(110.0) > show.level(84.0))
    }

    @Test
    fun `os golpes da luta caem nas batidas e acertam alguem`() {
        val dance = show(PerformerStyle.Fight).dance
        val blows = dance.rivals.flatMap { it.blows }
        assertTrue(blows.size > 20)
        assertTrue("dos dois lados", dance.rivals.map { it.side }.toSet() == setOf(-1, 1))
        assertTrue(dance.rivals.all { r -> r.blows.zipWithNext().all { (a, b) -> a.at < b.at } })
    }

    @Test
    fun `com a passagem suave ele agradece antes, sem trocar a danca`() {
        val whole = show(PerformerStyle.Dance)
        val short = show(PerformerStyle.Dance, finish = 108.0)
        assertEquals(108.0, short.seconds, 0.0)
        assertEquals(whole.dance.seed, short.dance.seed)
        assertEquals(whole.dance.keys.filter { it.at < 40 }.map { it.name }, short.dance.keys.filter { it.at < 40 }.map { it.name })
        assertEquals("bow", short.dance.keys.last().name)
        assertTrue(short.dance.kept.all { it.at <= 108 })
    }

    @Test
    fun `as marcas do quadro vem em ordem`() {
        for (style in PerformerStyle.entries) show(style).dance.kept.let { kept ->
            assertTrue("$style: ${kept.size}", kept.size in 20..400)
            assertTrue(kept.zipWithNext().all { (a, b) -> a.at <= b.at })
        }
    }

    @Test
    fun `as poses tem todas as medidas`() {
        assertTrue(Poses.names.size > 40)
        for (name in Poses.names) assertEquals(name, Poses.SIZE, Poses[name].size)
    }

    @Test
    fun `conta as silabas da letra`() {
        assertEquals(5, Rehearsals.countSyllables("Bola na rede"))
        assertEquals(3, Rehearsals.countSyllables("coração"))
        assertEquals(4, Rehearsals.countSyllables("ありがと"))
        assertEquals(0, Rehearsals.countSyllables("[Música]"))
        assertEquals(0, Rehearsals.countSyllables("♪"))
    }

    @Test
    fun `espalha as silabas ate o verso seguinte, no ritmo de uma fala`() {
        val lines = listOf(LyricsText.Line(10.0, "bola na rede"), LyricsText.Line(11.0, ""), LyricsText.Line(20.0, "sol"))
        val at = Rehearsals.syllables(lines) { it + 1 }
        assertEquals(6, at.size)
        assertEquals(11.0, at[0], 1e-9)
        assertTrue(at[4] < 12)
        assertEquals(21.0, at[5], 1e-9)
    }

    @Test
    fun `o jeito guardado volta, e um desconhecido vira Automatico`() {
        for (style in PerformerStyle.entries) assertEquals(style, PerformerStyle.of(style.id))
        assertNull(PerformerStyle.of("outro"))
        assertNull(PerformerStyle.of(null))
    }
}
