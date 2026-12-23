package com.slowcore.nativo.ui.backdrop.performer

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import androidx.core.graphics.createBitmap
import com.slowcore.nativo.ui.backdrop.CoverArt
import com.slowcore.nativo.ui.backdrop.SceneLive
import com.slowcore.nativo.ui.backdrop.SongStory
import com.slowcore.nativo.ui.backdrop.StoryBackdrop
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.smooth
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 27 · O Intérprete: um corpo de tinta que apresenta a música. Ela é ouvida inteira uma vez ([Rehearsals]) e vira uma
 * coreografia só dela, no jeito dela (Luta, Dança, Rock ou Lírico), que segue os altos e baixos e explode nos ápices. O que
 * ele faz pinta o quadro da música, que aparece inteiro no fim.
 */
internal class PerformerBackdrop(art: CoverArt, live: SceneLive, private val rehearsals: Rehearsals?) : StoryBackdrop(art, SongStory.of(null, null, 0), live) {
    private val stage = Stage(StageInks(accent, second), live.mood)
    private var show: Show? = null
    private var painting: StagePainting? = null

    /** De 0 (só a poça) a 1. Entre a espera e a dança, e na troca de música, ele derrete e volta. */
    private var rise = 0f
    private var listening = 0f
    private var ran = 0f
    private var real = 0f
    private var before = 0.0

    override val stillAt = 0f

    /** A apresentação da música que está tocando; null = ainda ouvindo. */
    private val ready: Show? get() = rehearsals?.show?.takeIf { it.uri == live.uri }

    override val busy: Boolean get() = ready !== show || rise < 1

    /** Deitado, ele fica no lugar da capa, e não em cima da onda. */
    override fun ground(high: Float, portrait: Boolean): Float =
        if (portrait && !still) super.ground(high, true) + LOWER else high * (if (still) 0.95f else 0.9f) + GROUND - Stage.FLOOR

    override fun advance(seconds: Float) {
        real += seconds
        ran += passed
        val next = ready
        if (next !== show) {
            rise -= seconds / SINK_S
            if (rise <= 0) {
                rise = 0f
                take(next)
            }
        } else {
            rise = (rise + seconds / RISE_S).coerceAtMost(1f)
        }
        val waiting = show == null && rehearsals != null && rehearsals.deaf != live.uri
        listening = (listening + (if (waiting) seconds else -seconds) * 2).coerceIn(0f, 1f)
    }

    private fun take(next: Show?) {
        show = next
        painting = next?.let { StagePainting(it, StageInks(accent, second)) }
    }

    override fun Canvas.scene() {
        if (still || Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return play(this)
        // antes do Android 10 a placa de vídeo não pinta a malha: a cena sai numa folha à parte
        val width = (wide * PLAIN_SCALE).roundToInt()
        val height = ((bottom - top) * PLAIN_SCALE).roundToInt()
        val sheet = sheet?.takeIf { it.width == width && it.height == height } ?: createBitmap(width, height).also {
            sheet = it
            sheetPlace.set(0f, top, wide, bottom)
        }
        sheet.eraseColor(Color.TRANSPARENT)
        val on = Canvas(sheet)
        on.scale(PLAIN_SCALE, PLAIN_SCALE)
        on.translate(0f, -top)
        play(on)
        sheetPlace.set(0f, top, wide, bottom)
        drawBitmap(sheet, null, sheetPlace, smoothPaint)
    }

    private var sheet: Bitmap? = null
    private val sheetPlace = RectF()
    private val smoothPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    private fun play(canvas: Canvas) {
        stage.wide = wide
        stage.middle = live.spots.cover?.takeIf { !still && size.width > size.height }?.let { it.center.x / unit } ?: (wide / 2)
        if (still) {
            // um pouco menor, para caber inteiro na miniatura
            canvas.drawColor(stage.inks.ground)
            canvas.scale(0.84f, 0.84f, wide / 2, bottom)
            stage.wait(canvas, 0f, 1f, 0f, top - 90, bottom, still = true)
            return
        }
        // com "Remover animações" o relógio não anda: ele já aparece de pé
        if (rise < 1 && !ValueAnimator.areAnimatorsEnabled()) {
            if (ready !== show) take(ready)
            rise = 1f
        }
        val show = show
        var finished = 0f
        if (show == null) {
            stage.wait(canvas, real, smooth(0f, 1f, rise), listening, top, bottom)
        } else {
            val t = live.secondsShown.coerceIn(0.0, show.seconds)
            // a mesma música de novo: ele nasce outra vez da poça
            if (t < before - 1 && before > show.seconds - 1.5) rise = 0f
            before = t
            val painting = painting!!
            painting.until(t)
            stage.draw(canvas, show, painting.page, t, ran, real, live.ambiences, smooth(0f, 1f, rise), top, bottom)
            finished = ease(show.seconds - 2.6, show.seconds - 0.4, t).toFloat()
        }
        ran = 0f
        real = 0f
        curtain(1 - 0.55f * finished)
    }

    /** Escurece em cima, atrás do nome da música, e embaixo, atrás dos controles. */
    private fun curtain(by: Float) {
        val mesh = stage.mesh
        mesh.box(-12f, top, wide + 12, top + 95, fade(stage.inks.ground, 0.6f * by), fade(stage.inks.ground, 0f))
        val from = if (size.height > size.width) GROUND - 8 - LOWER else bottom - 60
        val to = max(from + 1, minOf(bottom, from + 130))
        mesh.box(-12f, from, wide + 12, to, fade(BG, 0f), fade(BG, 0.86f * by))
        mesh.box(-12f, to, wide + 12, bottom + 1, fade(BG, 0.86f * by))
        mesh.flush()
    }

    private companion object {
        /** O palco desce um pouco, para a cabeça não encostar no nome da música quando ele flutua. */
        const val LOWER = 14f

        const val SINK_S = 0.45f
        const val RISE_S = 0.7f
        const val PLAIN_SCALE = 1.25f
    }
}
