package com.slowcore.nativo.ui.backdrop

import android.animation.ValueAnimator
import android.graphics.Canvas
import androidx.core.graphics.withClip
import androidx.core.graphics.withSave
import com.slowcore.nativo.ui.backdrop.dive.Pace
import com.slowcore.nativo.ui.backdrop.mural.Airs
import com.slowcore.nativo.ui.backdrop.mural.Artist
import com.slowcore.nativo.ui.backdrop.mural.Atelier
import com.slowcore.nativo.ui.backdrop.mural.Effort
import com.slowcore.nativo.ui.backdrop.mural.Material
import com.slowcore.nativo.ui.backdrop.mural.Mural
import com.slowcore.nativo.ui.backdrop.mural.Places
import com.slowcore.nativo.ui.backdrop.mural.SketchBoard
import com.slowcore.nativo.ui.backdrop.mural.Stills
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.performer.Rehearsals
import com.slowcore.nativo.ui.backdrop.world.SongPulse
import com.slowcore.nativo.ui.backdrop.world.chance
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * 25 · O Desenhista: um boneco de madeira num balanço pinta a capa num mural gigante enquanto a música toca. Parte calma
 * rende pouco; parte forte enche a folha. Desde a N7.8 cada uma das 7 velocidades é um lugar, um material e uma roupa
 * (quanto mais lenta, mais escuro e sozinho), cada um dos 12 ambientes muda a cena e a tinta, e inclinar o celular leva o
 * artista para aquele lado.
 */
internal class SketchBackdrop(art: CoverArt, story: SongStory, live: SceneLive, private val rehearsals: Rehearsals?, private val tilt: Tilt) : StoryBackdrop(art, story, live) {
    private val studio = Atelier(story, accent, second)
    private val brush = studio.brush
    private val stills = Stills(studio)
    private val artist = Artist(studio)
    private val places = Places(studio, stills)
    private val airs = Airs(studio, stills, artist)
    private val mural = Mural(studio, airs)
    private val plain = PlainSheet()
    private var board: SketchBoard? = null
    private var effort = Effort(null, story)
    private var heard: SongPulse? = null
    private var ambiences: List<String>? = null
    private var landed = false
    private var last = 0f
    private var behind = false
    private var turn = 0
    private var due = 0f
    private var duePassed = 0f

    override val stillAt = 0.5f
    override val busy: Boolean get() = behind || board?.busy == true || !studio.settled

    /** Onde a obra está de verdade: o dedo na onda não apaga a folha. */
    private val told: Float get() = if (still) stillAt else live.told

    private fun target(board: SketchBoard): Int {
        if (told >= DONE) return board.plan.upTo(1f)
        if (told <= 0) return 0
        val t = (if (still) stillAt else live.progress) * story.seconds
        val now = board.plan.upTo(effort.done(t.toDouble(), DONE * t / told))
        // só voltar na música apaga o que já foi feito
        return if (last - told > 1.5f / story.seconds) now else max(now, board.done)
    }

    /** A velocidade, os ambientes e a música de agora; o que já estava ligado quando a cena nasceu entra pronto. */
    private fun follow() {
        studio.aim(live.pace)
        if (live.ambiences !== ambiences) {
            val first = ambiences == null
            ambiences = live.ambiences
            studio.aim(live.ambiences)
            if (first) studio.snap()
        }
        val pulse = if (still) null else rehearsals?.song?.takeIf { it.uri == live.uri }?.pulse
        if (pulse !== heard) {
            heard = pulse
            effort = Effort(pulse, story)
        }
        studio.now.listen(pulse, story, if (still) (story.seconds * stillAt).toDouble() else live.secondsShown)
        studio.playing = live.playing || still
        studio.told = at
    }

    private fun ready(): SketchBoard? {
        val board = board ?: (if (still) SketchBoard(SketchBoard.prepare(art, story.seed), accent, second) else SketchBoard.of(art))?.also { board = it } ?: return null
        board.use(Material.of(if (still) Pace.Normal else live.pace))
        studio.material = board.material
        // sem animação (miniatura ou "Remover animações"), a folha já aparece no ponto
        if (still || !ValueAnimator.areAnimatorsEnabled()) board.advance(target(board), Long.MAX_VALUE)
        return board
    }

    override fun advance(seconds: Float) {
        follow()
        val board = ready() ?: return
        due += seconds
        duePassed += passed
        // a folha muda um quadro sim, um não: mandá-la inteira à placa de vídeo custa; o artista anda em todos
        if (turn++ % 2 == 0 || still) {
            val target = target(board)
            val jumped = abs(told - last) > JUMP_S / story.seconds
            board.advance(target, STROKES_NANOS, studio.lean)
            behind = target - board.done > 3
            board.step(due, duePassed, studio.tilt, studio[Air.Rain], behind)
            last = told
            due = 0f
            duePassed = 0f
            if (jumped) landed = false
        }
        studio.hold(board.now)
        if (!landed && !behind) {
            landed = true
            studio.land()
        }
        // o sensor mede para que lado o celular é puxado: para a direita, ele responde com o sinal trocado
        studio.step(seconds, passed, rate, if (tilt.felt) -tilt.pull else Float.NaN)
        if (studio.spilled) board.spill((studio.x - Atelier.LEFT) * Atelier.ZOOM, (studio.y - Atelier.TOP - 20) * Atelier.ZOOM, studio.ink)
    }

    override fun Canvas.scene() {
        follow()
        if (!still && !ValueAnimator.areAnimatorsEnabled()) studio.snap()
        val spot = spot(live.spots.cover)
        val side = spot?.width() ?: if (still) (bottom - top) * 0.8f else min(272f, (bottom - top) * 0.6f)
        studio.fit(spot?.left ?: (wide / 2 - side / 2), spot?.top ?: (top + if (still) (bottom - top) * 0.1f else 60f), side, wide, top, bottom, if (still) bottom else GROUND)
        stills.density = (unit * studio.scale).coerceAtMost(SHARPEST)
        val board = ready()
        if (board != null) {
            studio.hold(board.now)
            if (still || !ValueAnimator.areAnimatorsEnabled()) studio.land()
        }
        studio.compose()
        withSave {
            // daqui em diante, tudo nas medidas do ateliê
            scale(studio.scale, studio.scale)
            translate(0f, top / studio.scale - studio.ceiling)
            plain.draw(this, still, studio.span, studio.ceiling, studio.floor) {
                it.translate(-studio.left, 0f)
                paint(it, board)
            }
        }
    }

    private fun paint(canvas: Canvas, board: SketchBoard?) = with(studio) {
        brush.canvas = canvas
        canvas.withSave {
            // a pancada e o raio mexem na câmera
            val z = 1.012f + 0.012f * now.kick * (1 + 2.4f * this@with[Air.Bass]) + 0.03f * now.burst * exp(-now.since * 2)
            translate(180 + bolt * (chance(boltSeed) - 0.5f) * 6, 230f)
            scale(z, z)
            translate(-180f, -230f)
            if (board != null) places.page = board.page
            if (board != null || this@with[Pace.Slowed] < 0.004f) places.draw(airs.taken) { airs.places(it) }
            airs.behind()
            if (board != null) {
                mural.draw(board)
                val lonely = this@with[Pace.Super]
                if (lonely > 0.02f && this@with[Air.Vinyl] < 0.5f) {
                    brush.flush()
                    canvas.withClip(Atelier.LEFT, Atelier.TOP, Atelier.RIGHT, Atelier.LOW) {
                        artist.giant()
                        brush.flush()
                    }
                }
            }
            darkness()
            val candles = this@with[Pace.Super] * (1 - airs.taken)
            if (candles > 0.02f) places.candles(candles)
            if (board != null) artist.draw()
            artist.crumbs()
            airs.ahead()
            brush.flush()
        }
        // atrás do relógio e, embaixo, do nome e dos controles
        if (!still) brush.box(left, ceiling, right, ceiling + 110, fade(SHADE, 0.6f), fade(SHADE, 0f))
        brush.box(left, 352f, right, 392f, fade(BG, 0f), fade(BG, 0.42f))
        brush.box(left, 392f, right, ground, fade(BG, 0.42f), fade(BG, 0.55f))
        brush.box(left, ground, right, ground + 48, fade(BG, 0.55f), BG)
        brush.box(left, ground + 48, right, max(floor + 2, Stills.BOTTOM + 8), BG)
        brush.flush()
    }

    private val shadows = IntArray(ACROSS * ROWS)

    /** Nas músicas lentas só o lampião clareia: o resto da folha fica no escuro. */
    private fun darkness() = with(studio) {
        if (dark < 0.01f) return@with
        val cell = max(11f, max(span / (ACROSS - 2), (Stills.BOTTOM - ceiling) / (ROWS - 2)))
        val across = ceil((span + 10) / cell).toInt().coerceAtMost(ACROSS - 1)
        val rows = ceil((Stills.BOTTOM - ceiling + 10) / cell).toInt().coerceAtMost(ROWS - 1)
        val tone = if (this[Pace.Super] > 0.5f) NIGHT else DUSK
        for (j in 0..rows) for (i in 0..across) shadows[j * (across + 1) + i] = fade(tone, darkAt(left - 5 + i * cell, ceiling - 5 + j * cell))
        brush.sheet(left - 5, ceiling - 5, cell, across, rows, shadows)
        brush.light { lamplight() }
    }

    private companion object {
        /** O tempo de cada quadro para pôr a pintura em dia. */
        const val STROKES_NANOS = 6_000_000L

        /** A obra acaba um pouco antes da música, para ele ter tempo de sentar em cima dela. */
        const val DONE = 0.985f

        /** A música andou mais que isto de uma vez: o artista já aparece no lugar. */
        const val JUMP_S = 2f

        /** Pontos da tela por ponto do ateliê, no máximo: além disso, a imagem parada só pesa. */
        const val SHARPEST = 2.5f
        const val ACROSS = 60
        const val ROWS = 60
        const val SHADE = 0x060910
        const val NIGHT = 0x040307
        const val DUSK = 0x050914
    }
}
