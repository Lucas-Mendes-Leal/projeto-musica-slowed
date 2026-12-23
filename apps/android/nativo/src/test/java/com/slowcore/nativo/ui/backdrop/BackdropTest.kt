package com.slowcore.nativo.ui.backdrop

import com.slowcore.core.presets.PresetCatalog
import com.slowcore.nativo.playback.EffectChoice
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackdropTest {
    @Test
    fun aStallDoesNotMakeTheBackdropJump() {
        assertEquals(0.033f, BackdropPace.step(0, 33_000_000), 0.001f)
        assertEquals(BackdropPace.MAX_STEP_S, BackdropPace.step(0, 5_000_000_000), 0f)
        assertEquals(0f, BackdropPace.step(10, 0), 0f)
    }

    @Test
    fun stepsFollowTheScreen() {
        // de quantos em quantos quadros da tela o fundo anda
        fun every(hz: Int, gapMs: Float) = (1..9).first { BackdropPace.due(it * 1_000_000_000L / hz - 500_000, gapMs) }
        assertEquals(listOf(2, 3, 4), listOf(60, 90, 120).map { every(it, BackdropPace.CALM_MS) })
        assertEquals(listOf(1, 2, 2), listOf(60, 90, 120).map { every(it, BackdropPace.BODY_MS) })
        // numa tela de 90 Hz a cena pede 60
        assertEquals(listOf(true, true, false, true, true), listOf(59.94f, 60f, 90f, 120f, 119.88f).map(BackdropPace::fits60))
    }

    @Test
    fun automaticFollowsTheEffect() {
        fun auto(vararg ambiences: String, rate: Double = 1.0) = PlayerLook.of(PlayerBackground.Auto, vhs = false, ambiences.toList(), rate)
        assertEquals(PlayerLook(PlayerBackground.Depth, false), auto())
        assertEquals(PlayerLook(PlayerBackground.Depth, false), auto(rate = 0.8))
        assertEquals(PlayerLook(PlayerBackground.Rain, false), auto("rain", rate = 0.8))
        assertEquals(PlayerLook(PlayerBackground.Rain, true), auto("lofi", "rain"))
        assertEquals(PlayerLook(PlayerBackground.Depth, true), auto("cassette"))
        assertEquals(PlayerLook(PlayerBackground.Retro, false), auto(rate = 1.25))
        for (it in PlayerBackground.entries - PlayerBackground.Auto) assertEquals(PlayerLook(it, true), PlayerLook.of(it, true, listOf("rain"), 1.25))
    }

    /** Os ids que o Automático conhece existem no catálogo. */
    @Test
    fun automaticKnowsTheCatalogEffects() {
        for (id in listOf("rain", "storm", "lofi", "cassette", "vintage-radio")) assertTrue(id, PresetCatalog.byId(id) != null)
        for (id in listOf("nightcore", "sped-up")) {
            assertEquals(id, PlayerBackground.Retro, PlayerLook.of(PlayerBackground.Auto, false, emptyList(), EffectChoice(speedId = id).engine.rate).background)
        }
    }

    /** Uma hora de chuva: as gotas não se acumulam sem fim nem param de cair. */
    @Test
    fun rainStaysInsideItsLimits() {
        val rain = RainDrops(720f, 1500f, 1.75f, max = 60, Random(1))
        var moved = false
        repeat(3600 * 30) {
            rain.move(1 / 30f)
            assertTrue(rain.drops.size <= 60 && rain.beads.size <= RainDrops.MAX_BEADS)
            if (it > 3000 * 30) moved = moved || rain.drops.any { drop -> drop.speed > 0 }
        }
        assertTrue(moved)
        assertTrue(rain.drops.all { it.r <= 16 * 1.75f && it.r > 0 })
    }

    @Test
    fun blurredCoverIsDarkEnoughForTheText() {
        val white = CoverBlur.soften(IntArray(CoverBlur.SIDE * CoverBlur.SIDE) { -1 })
        for (pixel in white) assertTrue((pixel and 0xFF) <= CoverBlur.MAX_LUMA)
        val halves = CoverBlur.soften(IntArray(CoverBlur.SIDE * CoverBlur.SIDE) { if (it % CoverBlur.SIDE < 40) 0xFF000000.toInt() else 0xFF808080.toInt() })
        val row = halves.take(CoverBlur.SIDE).map { it and 0xFF }
        assertEquals(row.sorted(), row) // sem degrau: vai do escuro ao claro
        assertTrue(row[40] in row.first() + 10..row.last() - 10)
    }

    @Test
    fun theWayOfHoldingThePhoneBecomesTheCenter() {
        val tilt = Tilt()
        tilt.feel(0f, 7f)
        assertEquals(0f, tilt.y, 0f)
        tilt.feel(3f, 7f)
        assertTrue(tilt.x > 0.5f)
        repeat(600) { tilt.feel(3f, 7f) }
        assertEquals(0f, tilt.x, 0.01f)
    }

    /** Trocar o efeito muda só a velocidade: o disco continua de onde estava. */
    @Test
    fun theRecordTurnsAtTheSpeedOfTheEffect() {
        val vinyl = Vinyl()
        repeat(30) { vinyl.step(1 / 30f, 1f) }
        assertEquals(100f, vinyl.angle, 0.1f)
        repeat(30) { vinyl.step(1 / 30f, 0.8f) }
        assertEquals(180f, vinyl.angle, 0.1f)
        repeat(60) { vinyl.step(1 / 30f, 1.25f) }
        assertEquals(70f, vinyl.angle, 0.1f)
    }

    @Test
    fun unknownBackgroundGoesBackToTheDefault() {
        assertEquals(PlayerBackground.Classic, PlayerBackground.of(null))
        assertEquals(PlayerBackground.Classic, PlayerBackground.of("do futuro"))
        for (it in PlayerBackground.entries) assertEquals(it, PlayerBackground.of(it.id))
        assertEquals(PlayerBackground.entries.size, PlayerBackground.entries.map { it.id }.toSet().size)
    }
}
