package com.slowcore.nativo.ui.backdrop

import com.slowcore.core.audio.TrackWaveform
import com.slowcore.core.presets.PresetCatalog
import com.slowcore.nativo.playback.EffectChoice
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** N7.4: a lógica dos visuais com história e do Morador. O desenho é conferido no aparelho. */
class StoryTest {
    private fun wave(value: (Int) -> Float) = FloatArray(TrackWaveform.BARS) { value(it) }
    private val song = SongStory(wave { 0.5f + 0.4f * sin(it / 9f) }, 180f)

    // ---- o relevo da música ----

    @Test
    fun theSameSongAlwaysHasTheSameRelief() {
        val again = SongStory(wave { 0.5f + 0.4f * sin(it / 9f) }, 180f)
        assertEquals(song.seed, again.seed)
        assertArrayEquals(song.walk, again.walk, 0f)
        assertArrayEquals(SongStory.of(null, "a", 1000).walk, SongStory.of(null, "a", 1000).walk, 0f)
        assertFalse(SongStory.of(null, "a", 1000).walk.contentEquals(SongStory.of(null, "b", 1000).walk))
    }

    @Test
    fun aFlatOrSilentSongStillHasHills() {
        for (level in listOf(0f, 0.5f, 1f)) {
            val flat = SongStory(wave { level }, 180f)
            assertTrue(flat.walk.all { it in 0f..1f })
            assertTrue("nível $level", flat.walk.max() - flat.walk.min() > 0.5f)
        }
    }

    @Test
    fun theWorkOnlyGrowsAndEndsWithTheSong() {
        assertEquals(0f, song.done(0f), 0.001f)
        assertEquals(1f, song.done(1f), 0f)
        for (i in 1..100) assertTrue(song.done(i / 100f) >= song.done((i - 1) / 100f))
        // fora da música, nada quebra
        assertEquals(song.force(0f), song.force(-3f), 0f)
        assertEquals(song.force(1f), song.force(9f), 0f)
    }

    // ---- o efeito ----

    @Test
    fun everyPresetHasItsMood() {
        val moods = PresetCatalog.presets.associate { it.id to Mood.of(EffectChoice(speedId = it.id).engine.rate) }
        assertEquals(Mood.Kind.Slowed, moods["slowed-reverb"])
        assertEquals(Mood.Kind.Slowed, moods["daycore"])
        assertEquals(Mood.Kind.Nightcore, moods["nightcore"])
        assertEquals(Mood.Kind.Sped, moods["sped-up"])
        assertEquals(Mood.Kind.Normal, moods["normal"])
        val mood = Mood().apply { aim(1.28) }
        assertFalse(mood.settled)
        repeat(200) { mood.step(0.033f) }
        assertTrue(mood.settled)
        assertEquals(1f, mood.nightcore, 0.02f)
    }

    // ---- o momento ----

    private fun live(durationMs: Long = 180_000, overlap: Int = 0, rate: Float = 1f) = SceneLive().apply {
        playing = true
        song("a", 0, overlap, rate)
        feed(0, durationMs)
    }

    @Test
    fun thePositionWalksWithoutSteps() {
        val live = live()
        var before = 0f
        for (i in 1..300) {
            live.step(0.033f, 1.28f)
            // o tocador conta a posição de vez em quando, com um pouco de atraso
            if (i % 8 == 0) live.feed((i * 33 * 1.28).toLong() - 60, 180_000)
            assertTrue("passo $i", live.progress - before in -0.0001f..0.001f)
            before = live.progress
        }
        live.feed(120_000, 180_000) // pulou
        assertEquals(120f / 180, live.progress, 0.001f)
        // com "Remover animações" ninguém anda entre as leituras: cada uma vale na hora
        live.feed(120_250, 180_000, walking = false)
        assertEquals(120.25f / 180, live.progress, 0.0001f)
    }

    @Test
    fun aLateReadingIsCorrectedLittleByLittle() {
        val live = live()
        repeat(60) { live.step(1 / 60f, 1f) }
        live.feed(1_300, 180_000)
        var before = live.secondsShown
        repeat(300) {
            live.step(1 / 60f, 1f)
            assertTrue(live.secondsShown - before in 0.016..0.026)
            before = live.secondsShown
        }
        assertEquals(6.3, live.secondsShown, 0.01)
    }

    @Test
    fun theStoryEndsBeforeTheSongDoes() {
        val live = live(overlap = 6, rate = 0.8f)
        live.feed(((180 - 9 * 0.8) * 1000).toLong(), 180_000)
        assertEquals(1f, live.told, 0.001f)
        assertTrue(live.progress < 1)
        // numa música curtinha, o fim não come a história
        val short = live(durationMs = 20_000, overlap = 12)
        short.feed(14_000, 20_000)
        assertTrue(short.told < 0.9f)
        short.drag(0f)
        assertEquals(0f, short.toldShown, 0f)
        assertTrue(short.told > 0.7f)
    }

    @Test
    fun aVerseRisesInShortPieces() {
        assertEquals(listOf("um dois tr", "quatrocentos", "e"), SceneLive.pieces("um dois tr  quatrocentos e"))
        assertTrue(SceneLive.pieces("あ".repeat(30)).let { p -> p.size == 5 && p.joinToString("") == "あ".repeat(30) })
        assertEquals("a".repeat(40), SceneLive.pieces("a".repeat(40)).joinToString(""))
        val live = live()
        live.sing("[Música]")
        assertTrue(live.words.isEmpty())
        live.sing("oi")
        live.sing(null)
        assertTrue(live.words.isEmpty())
    }

    // ---- o Morador ----

    private val places = Pet.Places(Pet.Place(180f, 500f), Pet.Place(150f, 60f), Pet.Place(260f, 620f), Pet.Place(100f, 470f), 21f, 318f) { 450f - 10 * sin(it / 20) }

    private fun Pet.live(seconds: Float, playing: Boolean = true, dragging: Boolean = false, sleepy: Float? = null, progress: (Float) -> Float = { 0.4f }, each: () -> Unit = {}) {
        var at = 0f
        while (at < seconds) {
            step(0.033f, places, progress(at / seconds), playing, dragging, sleepy)
            each()
            at += 0.033f
        }
    }

    @Test
    fun heNeverLeavesTheScreen() {
        for (kind in Mood.Kind.entries) for (seed in 0..4) {
            val pet = Pet(Random(seed))
            pet.effectChanged(kind)
            val acts = HashSet<Pet.Act>()
            pet.live(240f, progress = { it }) {
                acts += pet.act
                assertTrue("$kind $seed ${pet.act} ${pet.x} ${pet.y}", pet.x in 0f..360f && pet.y in -60f..640f)
                assertTrue(pet.bubbles.size < 80)
            }
            // no Slowed ele só descansa e passeia
            assertTrue("$kind faz pouca coisa: $acts", acts.size >= if (kind == Mood.Kind.Slowed) 3 else 4)
        }
    }

    @Test
    fun heReactsToWhatHappens() {
        val pet = Pet(Random(1))
        pet.live(1f)
        assertEquals(Pet.Act.Push, pet.act)
        assertTrue(pet.touches(pet.x, pet.y - 20))
        assertFalse(pet.touches(pet.x + 80, pet.y))
        assertFalse("nos pés, o dedo leva a bolinha", pet.touches(pet.x + 15, pet.y - 8))
        pet.poke()
        assertEquals(Pet.Act.Poke, pet.act)
        pet.songChanged(ended = false)
        assertEquals(Pet.Act.Startle, pet.act)
        pet.songChanged(ended = false)
        pet.songChanged(ended = false)
        assertEquals("três pulos seguidos", Pet.Act.Cross, pet.act)
        pet.songChanged(ended = true)
        assertEquals(Pet.Act.Cheer, pet.act)
        pet.effectChanged(Mood.Kind.Nightcore)
        assertEquals(Pet.Act.Drink, pet.act)
        pet.live(0.2f, dragging = true)
        assertEquals(Pet.Act.Grab, pet.act)
        pet.live(0.2f)
        assertEquals(Pet.Act.Push, pet.act)
    }

    @Test
    fun withTheMusicPausedHeWaitsAndGetsQuiet() {
        val pet = Pet(Random(1))
        pet.live(3f)
        pet.live(12f, playing = false)
        assertEquals(Pet.Act.Wait, pet.act)
        assertEquals(180f, pet.x, 0.01f)
        assertFalse("não gasta bateria parado", pet.restless)
    }

    @Test
    fun heFollowsTheButtonWhenTheScreenTurns() {
        val pet = Pet(Random(1))
        pet.live(8f, playing = false)
        val turned = Pet.Places(Pet.Place(430f, 170f), null, null, Pet.Place(300f, 150f), 230f, 400f) { 140f }
        pet.step(0.033f, turned, 0.4f, playing = false, dragging = false, sleepy = null)
        assertEquals(430f, pet.x, 0f)
        assertEquals(170f, pet.y, 0f)
    }

    @Test
    fun withoutAnimationsHeJustSits() {
        val pet = Pet(Random(1))
        pet.live(1f)
        repeat(3) { pet.songChanged(ended = false) }
        pet.rest(places)
        assertEquals(Pet.Act.Wait, pet.act)
        assertEquals(180f, pet.x, 0f)
        assertTrue(pet.bubbles.isEmpty())
    }

    @Test
    fun heSleepsWithTheTimerAndWakes() {
        val pet = Pet(Random(1))
        pet.live(20f, sleepy = 0.2f)
        assertTrue(pet.awake)
        pet.live(20f, sleepy = 0.9f)
        assertFalse(pet.awake)
        pet.songChanged(ended = false)
        assertFalse("trocar de música não acorda", pet.awake)
        assertTrue(pet.dark > 0.3f)
        pet.live(0.3f) // o aviso chega antes da pausa
        pet.live(8f, playing = false)
        assertFalse("o timer acabou: continua dormindo", pet.awake)
        assertTrue("e a tela clareia", pet.dark < 0.02f)
        assertFalse(pet.restless)
        pet.live(1.5f)
        assertTrue("timer cancelado", pet.awake)
    }

    // ---- o Desenhista ----

    private fun picture(value: (Int, Int) -> Int) = IntArray(SketchPlan.SIDE * SketchPlan.SIDE) { value(it % SketchPlan.SIDE, it / SketchPlan.SIDE) }

    @Test
    fun theDrawingIsAlwaysTheSameAndInOrder() {
        val face = picture { x, y -> if ((x - 68) * (x - 68) + (y - 60) * (y - 60) < 1600) 0xFFE0B090.toInt() else 0xFF203050.toInt() }
        val plan = SketchPlan(face, 5)
        val again = SketchPlan(face, 5)
        assertEquals(plan.strokes.size, again.strokes.size)
        for (i in plan.strokes.indices) assertArrayEquals(plan.strokes[i].points, again.strokes[i].points, 0f)
        val kinds = plan.strokes.map { it.kind }
        assertEquals("contorno, sombra, tinta", kinds.sorted(), kinds)
        assertTrue(plan.strokes.any { it.kind == SketchPlan.Kind.Line })
        assertEquals(plan.strokes.size, plan.bins.sumOf { layer -> layer.sumOf { it.size } })
        assertEquals(0, plan.upTo(0f))
        assertEquals(plan.strokes.size, plan.upTo(1f))
        for (i in 1..100) assertTrue(plan.upTo(i / 100f) >= plan.upTo((i - 1) / 100f))
    }

    @Test
    fun coversWithoutLinesStillGetPaint() {
        for (color in listOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFF808080.toInt())) {
            val plan = SketchPlan(picture { _, _ -> color }, 1)
            assertTrue(plan.strokes.any { it.kind == SketchPlan.Kind.Paint })
            assertTrue(plan.strokes.all { s -> s.points.size >= 4 && s.points.all { it.isFinite() && it in -8f..SketchPlan.PAGE + 8f } })
        }
        // xadrez: linhas por toda parte, mas com limite
        assertTrue(SketchPlan(picture { x, y -> if ((x / 4 + y / 4) % 2 == 0) -1 else 0xFF000000.toInt() }, 1).strokes.size < 6000)
    }

    @Test
    fun theHillsStayInsideTheMap() {
        for (i in 0..50) assertTrue(WaveHills.height(song, i / 50f) in 0.2f..0.85f)
        assertEquals(PI.toFloat(), wrap(PI.toFloat() - 10, 10f), 0.001f)
    }
}
