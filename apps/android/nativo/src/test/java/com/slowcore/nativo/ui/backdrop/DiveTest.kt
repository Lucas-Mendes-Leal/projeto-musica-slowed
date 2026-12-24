package com.slowcore.nativo.ui.backdrop

import com.slowcore.core.audio.TrackWaveform
import com.slowcore.core.presets.PresetCatalog
import com.slowcore.nativo.playback.EffectChoice
import com.slowcore.nativo.ui.backdrop.dive.Pace
import com.slowcore.nativo.ui.backdrop.dive.Sea
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.world.hex
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** N7.7: a lógica do Mergulho: as 7 velocidades, o escuro e a inclinação. O desenho é conferido no aparelho. */
class DiveTest {
    private val story = SongStory(FloatArray(TrackWaveform.BARS) { 0.5f + 0.4f * sin(it / 9f) }, 180f)

    private fun sea(pace: Pace = Pace.Normal, told: Float = 0.4f, vararg airs: Air) = Sea(story, hex(0x5080C0), hex(0xC05080)).apply {
        aim(pace)
        aim(airs.map { it.id })
        snap()
        this.told = told
        now.listen(null, story, (told * story.seconds).toDouble())
        compose()
    }

    /** O celular inclinado em [lean] por [seconds]. */
    private fun Sea.hold(lean: Float, seconds: Float, rate: Float = 1f) = repeat((seconds * 60 + 0.5f).toInt()) {
        step(1 / 60f, 1 / 60f, rate, lean)
        compose()
    }

    private fun light(color: Int) = (color shr 16 and 0xFF) + (color shr 8 and 0xFF) + (color and 0xFF)

    @Test
    fun `cada preset do catalogo tem o seu jeito de descer`() {
        for (pace in Pace.entries) {
            assertTrue(pace.id, PresetCatalog.byId(pace.id) != null)
            assertEquals(pace, Pace.of(pace.id, 1.0))
            // sem saber o preset, a velocidade dele leva ao mesmo lugar; a do Daycore é quase a do Slowed
            val rate = EffectChoice(speedId = pace.id).engine.rate
            assertEquals(if (pace == Pace.Day) Pace.Slowed else pace, Pace.of(null, rate))
        }
    }

    @Test
    fun `quanto mais fundo mais escuro, e o super slowed mais que o slowed`() {
        val depths = listOf(0.05f, 0.25f, 0.5f, 0.9f)
        for (pace in listOf(Pace.Slowed, Pace.Super)) {
            val dark = depths.map { sea(pace, it).run { darkAt(20f, 40f) } }
            assertEquals(dark.sorted(), dark)
            assertTrue("$pace $dark", dark.last() > 0.9f)
        }
        for (told in depths) {
            val slowed = sea(Pace.Slowed, told)
            val far = sea(Pace.Super, told)
            assertTrue(far.abyss > slowed.abyss || slowed.abyss == 1f)
            assertTrue(far.sight < slowed.sight)
            assertTrue(light(far.above) < light(slowed.above))
        }
    }

    @Test
    fun `as velocidades rapidas nao tem escuro nem solidao`() {
        for (pace in listOf(Pace.Sped, Pace.Night)) {
            val sea = sea(pace, 0.8f)
            assertEquals(0f, sea.darkAt(20f, 40f), 0f)
            assertEquals(0f, sea.lonely(0.7f, 1f, 1f), 0f)
        }
        assertTrue(light(sea(Pace.Sped, 0.8f).above) > light(sea(Pace.Normal, 0.8f).above))
    }

    private val Pace.rate get() = EffectChoice(speedId = id).engine.rate.toFloat()

    /** Quantos segundos ele leva de uma parede à outra, com o celular bem inclinado. */
    private fun crossing(pace: Pace, told: Float): Float {
        val sea = sea(pace, told)
        sea.hold(0f, 0.2f, pace.rate)
        val edge = if (pace == Pace.Night) 108f else 88f
        var time = 0f
        while (sea.x > edge && time < 30) {
            sea.hold(-0.8f, 1 / 60f, pace.rate)
            time += 1 / 60f
        }
        assertTrue("$pace na esquerda: ${sea.x}", sea.x <= edge && sea.face < -0.9f)
        time = 0f
        while (sea.x < 360 - edge && time < 30) {
            sea.hold(0.8f, 1 / 60f, pace.rate)
            time += 1 / 60f
        }
        assertTrue("$pace na direita: ${sea.x}", sea.x < 330 && sea.face > 0.9f)
        return time
    }

    @Test
    fun `atravessar o mar pesa, segue a velocidade e demora mais no fundo`() {
        val normal = crossing(Pace.Normal, 0.1f)
        for (pace in Pace.entries) {
            val high = crossing(pace, 0.1f)
            val low = crossing(pace, 0.85f)
            println("TRAVESSIA $pace ${pace.rate}x raso $high fundo $low")
            assertTrue("$pace $high", high > 6)
            assertTrue("$pace $high a $low", low > high * 1.2f && low < high * 1.6f)
            if (pace != Pace.Night) assertEquals("$pace", normal / pace.rate, high, normal * 0.12f)
        }
        assertTrue(crossing(Pace.Night, 0.1f) < crossing(Pace.Sped, 0.1f))
    }

    @Test
    fun `voltar o celular ao meio nao empurra para o outro lado`() {
        val sea = sea()
        sea.hold(0f, 0.2f)
        sea.hold(0.7f, 4f)
        val before = sea.x
        sea.hold(0f, 1.5f)
        assertTrue("${sea.x} de $before", sea.x > before - 45)
    }

    @Test
    fun `segurar torto vira o centro, e sem sensor ele passeia sozinho`() {
        val sea = sea()
        sea.hold(0.6f, 0.1f)
        assertEquals(0f, sea.tilt, 0.01f)
        val alone = sea()
        var least = 400f
        var most = 0f
        repeat(70) {
            alone.hold(Float.NaN, 1f)
            least = minOf(least, alone.x)
            most = maxOf(most, alone.x)
        }
        assertTrue("$least a $most", least > 40 && most < 320 && most - least > 90)
    }

    @Test
    fun `chacoalhar assusta e passa`() {
        val sea = sea()
        sea.hold(0f, 0.2f)
        repeat(8) { sea.hold(if (it % 2 == 0) 0.9f else -0.9f, 0.12f) }
        assertTrue(sea.shake > 0.5f)
        sea.hold(0f, 4f)
        assertTrue(sea.shake < 0.05f)
    }

    @Test
    fun `os ambientes que nao cabem juntos nao se misturam`() {
        val sea = sea(airs = arrayOf(Air.Water, Air.Mall))
        assertEquals(1f, sea[Air.Water] + sea[Air.Mall], 0f)
        assertEquals(0f, sea(airs = arrayOf(Air.Rain, Air.Water))[Air.Rain], 0f)
        assertTrue(sea(airs = arrayOf(Air.Rain, Air.Vinyl)).let { it[Air.Rain] == 1f && it[Air.Vinyl] == 1f })
    }

    @Test
    fun `a troca de velocidade e aos poucos e termina`() {
        val sea = sea(Pace.Slowed)
        sea.aim(Pace.Ultra)
        assertTrue(!sea.settled)
        sea.step(1 / 60f, 0f, 1f, Float.NaN)
        assertTrue(sea[Pace.Ultra] in 0.01f..0.2f && abs(sea[Pace.Ultra] + sea[Pace.Slowed] - 1) < 0.01f)
        repeat(240) { sea.step(1 / 60f, 0f, 1f, Float.NaN) }
        assertTrue(sea.settled)
    }
}
