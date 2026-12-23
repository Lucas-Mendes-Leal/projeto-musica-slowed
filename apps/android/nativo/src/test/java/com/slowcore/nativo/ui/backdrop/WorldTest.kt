package com.slowcore.nativo.ui.backdrop

import com.slowcore.core.audio.SongMap
import com.slowcore.core.audio.TrackWaveform
import com.slowcore.core.presets.PresetCatalog
import com.slowcore.nativo.playback.EffectChoice
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.world.Grade
import com.slowcore.nativo.ui.backdrop.world.Moment
import com.slowcore.nativo.ui.backdrop.world.Shade
import com.slowcore.nativo.ui.backdrop.world.SongPulse
import com.slowcore.nativo.ui.backdrop.world.World
import com.slowcore.nativo.ui.backdrop.world.hex
import com.slowcore.nativo.ui.backdrop.world.mix
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** N7.6: a lógica do Mundo da Música: o pulso, o relevo, o efeito e os ambientes. O desenho é conferido no aparelho. */
class WorldTest {
    private val story = SongStory(FloatArray(TrackWaveform.BARS) { 0.5f + 0.4f * sin(it / 9f) }, 120f)

    /** Uma batida a cada meio segundo, uma pancada forte por segundo e um ápice aos 60. */
    private fun map(beats: DoubleArray = DoubleArray(240) { it * 0.5 }, hits: List<SongMap.Hit> = List(120) { SongMap.Hit(it * 1.0, 0, 0.8) }) =
        SongMap(120.0, 120.0, beats, hits, emptyList(), listOf(SongMap.Drop(60.0, 1.0)), IntArray(1200) { if (it < 600) 30 else 99 }, IntArray(1200), IntArray(1200))

    private val moment = Moment()

    @Test
    fun `cada batida acende e apaga`() {
        val pulse = SongPulse(map())
        moment.listen(pulse, story, 80.0)
        val on = moment.pulse
        moment.listen(pulse, story, 80.45)
        assertTrue(on > 0.9f && moment.pulse < 0.1f)
        assertEquals(160.9f, moment.beat, 0.01f)
        assertEquals(80, moment.hit)
        assertEquals(0.45f, moment.hitAge, 0.001f)
        assertTrue("a parte forte pulsa mais que a calma", on > SongPulse(map()).let { moment.listen(it, story, 20.0); moment.pulse } + 0.2f)
    }

    @Test
    fun `o mundo prende o ar antes do apice e explode nele`() {
        val pulse = SongPulse(map())
        moment.listen(pulse, story, 55.0)
        assertEquals(0f, moment.hold, 0f)
        assertEquals(0f, moment.burst, 0f)
        moment.listen(pulse, story, 59.8)
        assertTrue(moment.hold > 0.9f)
        moment.listen(pulse, story, 60.05)
        assertTrue(moment.burst > 0.9f && moment.hold == 0f)
        moment.listen(pulse, story, 75.0)
        assertTrue(moment.burst < 0.01f)
    }

    @Test
    fun `sem ouvir a musica, ou numa musica vazia, ele anda calmo`() {
        val empty = SongPulse(SongMap(3.0, 100.0, DoubleArray(0), emptyList(), emptyList(), emptyList(), IntArray(0), IntArray(0), IntArray(0)))
        for (pulse in listOf(null, empty)) for (t in listOf(0.0, 1.0, 500.0)) {
            moment.listen(pulse, story, t)
            assertEquals(0f, moment.kick, 0f)
            assertEquals(0f, moment.burst, 0f)
            assertTrue(listOf(moment.force, moment.quick, moment.beat, moment.pulse).all(Float::isFinite))
        }
        moment.listen(null, story, 10.0)
        assertEquals(16f, moment.beat, 0.01f)
    }

    private fun world(rate: Double, vararg airs: Air) = World(story, hex(0x5080C0), hex(0xC05080), Mood().apply { aim(rate); snap() }).apply {
        aim(airs.map { it.id })
        snap()
        step(0.033f, 0.033f, rate.toFloat())
    }

    @Test
    fun `super e ultra slowed viram ilhas, e os outros lentos nao`() {
        val deep = PresetCatalog.presets.associate { it.id to EffectChoice(speedId = it.id).engine.rate }.mapValues { (_, rate) -> Mood().apply { aim(rate); snap() } }
        for ((id, mood) in deep) assertEquals(id, if (mood.kind == Mood.Kind.Slowed && EffectChoice(speedId = id).engine.rate < 0.785) 1f else 0f, mood.deep, 0f)
        assertEquals(0f, deep.getValue("slowed-reverb").deep, 0f)
        assertEquals(0f, deep.getValue("daycore").deep, 0f)
        assertTrue(deep.values.any { it.deep == 1f && it.settled })
    }

    @Test
    fun `todo efeito com todo ambiente tem chao, cores e passo`() {
        val pulse = SongPulse(map())
        for (rate in listOf(1.0, 0.85, 0.7, 1.15, 1.28)) for (air in Air.entries) {
            val world = world(rate, air)
            for (t in listOf(0.0, 60.0, 119.9)) {
                world.told = (t / 120).toFloat()
                world.now.listen(pulse, story, t)
                world.compose()
                for (x in -60..420 step 20) assertTrue("$rate $air $t $x", world.land(x.toFloat()) in 250f..420f)
                assertTrue(world.stride.isFinite() && world.zoom.isFinite() && world.shakeX.isFinite())
                for (color in listOf(world.above, world.middle, world.low, world.ground, world.ink, world.halo)) assertEquals(0xFF, color ushr 24)
            }
        }
    }

    @Test
    fun `dois lugares nao cabem na mesma cena`() {
        val both = world(1.0, Air.Water, Air.Mall, Air.Rain, Air.Vinyl, Air.Tape)
        assertEquals(1f, both[Air.Water], 0f)
        assertEquals(1f, both[Air.Vinyl], 0f)
        for (air in listOf(Air.Mall, Air.Rain, Air.Tape)) assertEquals(air.id, 0f, both[air], 0f)
        val fits = world(1.0, Air.Rain, Air.Radio, Air.Room)
        for (air in listOf(Air.Rain, Air.Radio, Air.Room)) assertEquals(air.id, 1f, fits[air], 0f)
        assertTrue(fits.settled)
    }

    @Test
    fun `os ambientes sao os do catalogo`() {
        assertEquals(PresetCatalog.ambienceGroupOrder.flatMap { PresetCatalog.ambienceGroups[it].orEmpty() }.toSet(), Air.entries.map { it.id }.toSet())
    }

    @Test
    fun `o passo segue a batida perto do ritmo de cada efeito`() {
        for ((rate, steps) in listOf(1.0 to 1.75f, 0.85 to 1.25f, 1.28 to 2.7f)) {
            val world = world(rate)
            fun stride(t: Double): Float {
                world.now.listen(SongPulse(map()), story, t)
                world.compose()
                return world.stride
            }
            val perSecond = (stride(41.0) - stride(40.0)) / Math.PI.toFloat() * rate.toFloat()
            assertTrue("$rate: $perSecond", perSecond in steps * 0.7f..steps * 1.42f)
        }
    }

    @Test
    fun `as cores se misturam e o filtro nao mexe no fundo da tela`() {
        assertEquals(hex(0x7F7F7F), mix(hex(0), hex(0xFFFFFF), 0.5f))
        assertEquals(0x7F, mix(0, hex(0), 0.5f) ushr 24)
        val shade = Shade().of(0f, hex(0), 10f, hex(0xFFFFFF))
        assertEquals(hex(0), shade.at(-5f))
        assertEquals(hex(0xFFFFFF), shade.at(50f))
        assertTrue(abs((shade.at(5f) and 0xFF) - 127) <= 2)
        val grade = Grade()
        assertNull(grade.set(0f, 0f, 0f))
        grade.set(0f, 0f, 1f)!!.let {
            assertEquals(StoryBackdrop.BG, it.of(StoryBackdrop.BG))
            val old = it.of(hex(0x4080FF))
            assertTrue("a foto velha fica marrom", (old shr 16 and 0xFF) > (old and 0xFF))
        }
    }
}
