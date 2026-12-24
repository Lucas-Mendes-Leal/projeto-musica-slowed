package com.slowcore.nativo.ui.backdrop

import com.slowcore.core.audio.TrackWaveform
import com.slowcore.nativo.playback.EffectChoice
import com.slowcore.nativo.ui.backdrop.dive.Pace
import com.slowcore.nativo.ui.backdrop.mural.Atelier
import com.slowcore.nativo.ui.backdrop.mural.Effort
import com.slowcore.nativo.ui.backdrop.mural.Material
import com.slowcore.nativo.ui.backdrop.mural.Route
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.world.hex
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** N7.8: a lógica do Desenhista: o caminho da pintura, o ritmo do trabalho, o peso do artista e o escuro. O desenho é conferido no aparelho. */
class MuralTest {
    private val story = SongStory(FloatArray(TrackWaveform.BARS) { if (it < TrackWaveform.BARS / 2) 0.2f + 0.05f * sin(it / 9f) else 0.9f + 0.05f * sin(it / 7f) }, 180f)
    private val plan = SketchPlan(IntArray(SketchPlan.SIDE * SketchPlan.SIDE) { i -> hex((i % SketchPlan.SIDE) * 0x010100 + ((i / 700) % 7) * 0x1E) }, 5)

    private fun studio(pace: Pace = Pace.Normal, told: Float = 0.4f, vararg airs: Air) = Atelier(story, hex(0x5080C0), hex(0xC05080)).apply {
        aim(pace)
        aim(airs.map { it.id })
        snap()
        this.told = told
        now.listen(null, story, (told * story.seconds).toDouble())
        fit(44f, 120f, 272f, 360f, 0f, 802f, 500f)
        hold(null)
        land()
        compose()
    }

    private val Pace.rate get() = EffectChoice(speedId = id).engine.rate.toFloat()

    private fun Atelier.run(seconds: Float, lean: Float = 0f, each: () -> Unit = {}) = repeat((seconds * 60 + 0.5f).toInt()) {
        step(1 / 60f, 1 / 60f, pace.rate, lean)
        compose()
        each()
    }

    @Test
    fun `cada velocidade tem o seu material`() = assertEquals(Pace.entries.size, Pace.entries.map(Material::of).toSet().size)

    @Test
    fun `cada traco e pintado uma vez so, camada por camada`() {
        for (lean in listOf(0f, 1f, -1f)) {
            val route = Route(plan)
            val seen = HashSet<Int>()
            var layer = 0
            while (true) {
                val s = route.next(lean) ?: break
                assertTrue(seen.add(s.id))
                assertTrue(s.layer >= layer)
                layer = s.layer
            }
            assertEquals(plan.strokes.size, seen.size)
            assertEquals(plan.strokes.size, route.done)
            assertNull(route.next(lean))
        }
    }

    @Test
    fun `inclinar o celular leva a pintura para aquele lado`() {
        fun middle(lean: Float) = Route(plan).run { List(plan.bins[0].sumOf { it.size } / 4) { next(lean)!!.lastX }.average() }
        assertTrue(middle(1f) > middle(-1f) + SketchPlan.PAGE / 3)
    }

    @Test
    fun `parte calma rende pouco, parte forte rende muito, e a obra acaba`() {
        val effort = Effort(null, story)
        val end = 177f
        var before = 0f
        for (i in 0..180) effort.done(i.toDouble(), end).let {
            assertTrue(it >= before)
            before = it
        }
        assertEquals(1f, effort.done(end.toDouble(), end), 0f)
        val calm = effort.done(60.0, end) - effort.done(30.0, end)
        val strong = effort.done(150.0, end) - effort.done(120.0, end)
        assertTrue("$calm $strong", strong > calm * 1.8f)
    }

    @Test
    fun `o artista e pesado, e mais lento nas musicas lentas`() {
        fun late(pace: Pace): Float {
            val studio = studio(pace)
            val from = studio.x
            studio.hold(SketchPlan.Stroke(SketchPlan.Kind.Line, floatArrayOf(0f, 200f, 530f, 200f), 1f))
            var fastest = 0f
            var time = 0f
            studio.run(20f) {
                fastest = maxOf(fastest, abs(studio.speed))
                if (abs(studio.x - from) < 60) time += 1 / 60f
            }
            assertTrue("$pace $fastest", fastest < 140f)
            assertTrue(studio.x.isFinite() && studio.swing.isFinite())
            return time
        }
        assertTrue(late(Pace.Ultra) > late(Pace.Slowed))
        assertTrue(late(Pace.Slowed) > late(Pace.Normal))
        assertTrue(late(Pace.Normal) > late(Pace.Night))
    }

    @Test
    fun `inclinado, ele vai para aquele lado, e no fim senta em cima da obra`() {
        fun place(lean: Float) = studio().run {
            run(0.3f)
            run(6f, lean)
            x
        }
        assertTrue(place(0.8f) > place(-0.8f) + 40)
        val done = studio(told = 1f)
        done.run(3f)
        assertEquals(180f, done.x, 6f)
        assertEquals(Atelier.TOP, done.y, 10f)
        assertTrue(done.sit > 0.9f)
    }

    @Test
    fun `so as lentas tem escuro, e o super slowed mais que o slowed`() {
        fun corner(pace: Pace) = studio(pace).darkAt(5f, 5f)
        for (pace in listOf(Pace.Normal, Pace.Day, Pace.Sped, Pace.Night, Pace.Ultra)) assertEquals(0f, corner(pace), 0f)
        assertTrue(corner(Pace.Super) > corner(Pace.Slowed) + 0.15f)
        assertTrue(corner(Pace.Slowed) > 0.4f)
        val slowed = studio(Pace.Slowed)
        assertTrue("perto do lampião dá para ver", slowed.darkAt(slowed.x, slowed.y - 30) < 0.2f)
    }

    @Test
    fun `o mural cabe na tela em pe e deitada`() {
        val studio = studio()
        assertEquals(0f, studio.left, 0.01f)
        assertEquals(360f, studio.right, 0.01f)
        assertEquals(Atelier.TOP - 120, studio.ceiling, 0.01f)
        studio.fit(60f, 80f, 136f, 800f, 44f, 404f, 404f)
        assertEquals(0.5f, studio.scale, 0.001f)
        assertEquals(1600f, studio.span, 0.1f)
        assertTrue(studio.shelf < studio.ground)
        assertEquals(44f, 80f - (Atelier.TOP - studio.ceiling) * studio.scale, 0.01f)
    }
}
