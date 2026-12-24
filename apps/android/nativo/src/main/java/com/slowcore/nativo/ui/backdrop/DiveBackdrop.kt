package com.slowcore.nativo.ui.backdrop

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import com.slowcore.nativo.ui.backdrop.dive.Abyss
import com.slowcore.nativo.ui.backdrop.dive.Climate
import com.slowcore.nativo.ui.backdrop.dive.Lens
import com.slowcore.nativo.ui.backdrop.dive.Pace
import com.slowcore.nativo.ui.backdrop.dive.Sea
import com.slowcore.nativo.ui.backdrop.dive.Swimmer
import com.slowcore.nativo.ui.backdrop.dive.Towns
import com.slowcore.nativo.ui.backdrop.dive.Water
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.performer.Rehearsals
import com.slowcore.nativo.ui.backdrop.world.hex
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 23 · O Mergulho: a música é uma descida, da superfície ao fundo do mar, onde a capa sai de um baú; os versos sobem em
 * bolhas. Desde a N7.7 cada uma das 7 velocidades é um jeito de descer (quanto mais lenta, mais escuro e sozinho, até o mar
 * virar espaço no Ultra Slowed; as rápidas são cheias de vida), cada um dos 12 ambientes muda o lugar, e inclinar o celular
 * leva o mergulhador de um lado ao outro.
 */
internal class DiveBackdrop(art: CoverArt, story: SongStory, live: SceneLive, private val rehearsals: Rehearsals?, private val tilt: Tilt) : StoryBackdrop(art, story, live) {
    private val sea = Sea(story, accent, second)
    private val brush = sea.brush
    private val water = Water(sea)
    private val gulf = Abyss(sea, water)
    private val towns = Towns(sea, water)
    private val climate = Climate(sea, water)
    private val lens = Lens(sea)
    private val swimmer = Swimmer(sea)
    private val sheet = PlainSheet()
    private lateinit var label: Bitmap
    private val coverPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val treasure = RectF()
    private val rounded = Path()
    private var ambiences: List<String>? = null
    private var before = -1f

    override val stillAt = 0.4f
    override val busy: Boolean get() = !sea.settled || swimmer.busy

    override fun start() {
        val side = 168
        label = createBitmap(side, side)
        Canvas(label).drawCircle(side / 2f, side / 2f, side / 2f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(art.sharp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(side.toFloat() / art.sharp.width, side.toFloat() / art.sharp.height) }) }
        })
    }

    /** A velocidade e os ambientes de agora; os que já estavam ligados quando a cena nasceu entram prontos. */
    private fun follow() {
        sea.aim(live.pace)
        if (live.ambiences !== ambiences) {
            val first = ambiences == null
            ambiences = live.ambiences
            sea.aim(live.ambiences)
            if (first) {
                sea.snap()
                swimmer.snap()
            }
        }
        sea.playing = live.playing || still
        sea.told = at
    }

    override fun advance(seconds: Float) {
        follow()
        if (abs(at - before) > 0.03f) {
            swimmer.clear()
            gulf.forget()
        }
        before = at
        // o sensor mede para que lado o celular é puxado: para a direita, ele responde com o sinal trocado
        sea.step(seconds, passed, rate, if (tilt.felt) -tilt.pull else Float.NaN)
        swimmer.step(seconds, passed, live.words.takeIf { live.dragged == null })
        climate.step(passed)
        towns.step(passed)
    }

    override fun Canvas.scene() {
        follow()
        if (!still && !ValueAnimator.areAnimatorsEnabled()) {
            sea.snap()
            swimmer.snap()
        }
        sea.wide = wide
        sea.top = top
        sea.bottom = bottom
        swimmer.ceiling = spot(live.spots.cover)?.bottom ?: (top + 60)
        val pulse = rehearsals?.song?.takeIf { it.uri == live.uri }?.pulse
        sea.now.listen(pulse, story, if (still) (story.seconds * stillAt).toDouble() else live.secondsShown)
        sea.compose()
        sheet.draw(this, still, wide, top, bottom) { paint(it) }
    }

    private fun paint(canvas: Canvas) = with(sea) {
        brush.canvas = canvas
        canvas.withSave {
            // a pancada, o raio e a correnteza mexem na câmera
            translate(middle + shakeX, 260 + shakeY)
            rotate(sway * 57.3f)
            val z = zoom + abs(sway)
            scale(z, z)
            translate(-middle, -260f)
            inTheSea()
            brush.flush()
        }
        lens.draw()
        if (!still) brush.box(0f, top, wide, top + 130, 0x8C060910.toInt(), 0x060910)
        brush.box(0f, 400f, wide, 520f, BG and 0xFFFFFF, BG)
        brush.box(0f, 520f, wide, this@DiveBackdrop.bottom + 2, BG)
        brush.flush()
        if (!still) depth(canvas)
    }

    private fun inTheSea() = with(sea) {
        val open = (1 - this[Air.Phonk]) * (1 - this[Air.Mall])
        val quiet = open * (1 - this[Air.Vinyl] * 0.75f) * (1 - this[Air.Concert] * 0.6f)
        val space = this[Pace.Ultra] * open
        val town = this[Pace.Day] * open * (1 - this[Air.Vinyl])
        val lonely = (this[Pace.Slowed] + this[Pace.Super]) * quiet
        water.back()
        if (space > 0.02f) gulf.cosmos(space)
        if (this[Air.Vinyl] > 0.02f) climate.record(this[Air.Vinyl], label)
        if (town > 0.02f) towns.city(town)
        gulf.forget()
        if (lonely > 0.02f) gulf.giant(lonely)
        if (this[Air.Concert] > 0.02f) climate.stage(this[Air.Concert])
        if (this[Air.Phonk] > 0.02f) climate.hunt(this[Air.Phonk])
        if (max(this[Air.Rain], this[Air.Storm]) < 0.5f) water.surface()
        if (this[Air.Mall] > 0.02f) climate.mall(this[Air.Mall])
        val walls = 1 - max(this[Pace.Ultra], this[Air.Mall])
        water.walls(near = false, a = walls)
        water.whale()
        if (this[Air.Storm] > 0.02f) climate.maelstrom(this[Air.Storm])
        if (this[Air.Tape] > 0.02f) climate.tapes(this[Air.Tape])
        if (this[Air.Radio] > 0.02f) climate.submarine(this[Air.Radio])
        if (this[Air.Water] > 0.02f) climate.home(this[Air.Water])
        water.walls(near = true, a = walls)
        water.corals(walls * (1 - this[Pace.Sped]))
        val feast = this[Pace.Sped] * (1 - this[Air.Mall])
        if (feast > 0.02f) towns.reef(feast)
        if (this[Air.Bass] > 0.02f) climate.clams(this[Air.Bass])
        water.shoals()
        water.jellies()
        water.angler()
        water.seabed { x, y, side, turn -> chest(x, y, side, turn) }
        water.snow()
        swimmer.aim()
        gulf.darkness()
        val last = min(1f, this[Pace.Slowed] + 0.8f * this[Pace.Super] + 0.5f * this[Pace.Day]) * quiet
        if (last > 0.02f) gulf.lastLight(last)
        if (this[Pace.Super] * open > 0.02f) gulf.verge(this[Pace.Super] * open)
        gulf.eye()
        if (town > 0.02f) towns.cityLights(town)
        if (this[Air.Phonk] > 0.02f) climate.eyes(this[Air.Phonk])
        if (this[Air.Storm] > 0.02f) climate.strike(this[Air.Storm])
        if (this[Pace.Night] > 0.02f) towns.neon(this[Pace.Night] * (1 - this[Air.Phonk] * 0.7f))
        if (this[Air.Bass] > 0.02f) climate.sonar(this[Air.Bass])
        if (this[Air.Round] > 0.02f) climate.orbit(this[Air.Round], front = false)
        gulf.apex()
        swimmer.draw()
        if (this[Air.Round] > 0.02f) climate.orbit(this[Air.Round], front = true)
        swimmer.drawBubbles()
        if (this[Air.Rain] > 0.02f) climate.rain(this[Air.Rain], storm = false)
        if (this[Air.Storm] > 0.02f) climate.rain(this[Air.Storm], storm = true)
        if (this[Air.Concert] > 0.02f) climate.crowd(this[Air.Concert])
    }

    /** A capa sai do baú, no fundo do mar. */
    private fun chest(x: Float, y: Float, side: Float, turn: Float) {
        brush.flush()
        brush.canvas.withSave {
            translate(x, y)
            rotate(turn * 57.3f)
            treasure.set(-side / 2, -side / 2, side / 2, side / 2)
            rounded.rewind()
            rounded.addRoundRect(treasure, 9f, 9f, Path.Direction.CW)
            withSave {
                clipPath(rounded)
                drawBitmap(art.sharp, null, treasure, coverPaint)
            }
            line.color = hex(0xFFE09A)
            line.strokeWidth = 2f
            drawPath(rounded, line)
        }
    }

    /** Quantos metros já desceu: 5 por segundo de música. */
    private fun depth(canvas: Canvas) {
        if (sea.told < 0.02f || sea.landscape || live.spots.play == null) return
        val y = (spot(live.spots.cover)?.bottom ?: (top + 80)) + 14
        val text = "${(sea.told * story.seconds * 5).toInt()} m de fundo"
        val letters = sea.letters
        letters.textAlign = Paint.Align.RIGHT
        letters.textSize = 12f
        letters.color = 0xA0000A19.toInt()
        canvas.drawText(text, wide - 21, y + 1, letters)
        letters.color = 0xD9E1F0FA.toInt()
        canvas.drawText(text, wide - 22, y, letters)
        letters.textAlign = Paint.Align.CENTER
    }
}
