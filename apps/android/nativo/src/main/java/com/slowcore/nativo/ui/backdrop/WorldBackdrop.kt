package com.slowcore.nativo.ui.backdrop

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush as Gradient
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.performer.Rehearsals
import com.slowcore.nativo.ui.backdrop.world.Heaven
import com.slowcore.nativo.ui.backdrop.world.Land
import com.slowcore.nativo.ui.backdrop.world.PI
import com.slowcore.nativo.ui.backdrop.world.Places
import com.slowcore.nativo.ui.backdrop.world.Traveller
import com.slowcore.nativo.ui.backdrop.world.Weather
import com.slowcore.nativo.ui.backdrop.world.World
import com.slowcore.nativo.ui.backdrop.world.mix
import kotlin.math.sin

/**
 * 21 · O Mundo da Música: as montanhas são a onda da música e um viajante anda por elas, do amanhecer (começo) à noite
 * (fim), no passo da batida. A capa é a lua. Desde a N7.6 cada efeito tem o seu jeito de viajar e cada um dos 12 ambientes,
 * o seu lugar. A música é ouvida uma vez ([Rehearsals]); até ela ficar pronta, ele anda num passo calmo.
 */
internal class WorldBackdrop(art: CoverArt, story: SongStory, live: SceneLive, private val rehearsals: Rehearsals?) : StoryBackdrop(art, story, live) {
    private val world = World(story, accent, second, live.mood)
    private val brush = world.brush
    private val heaven = Heaven(world)
    private val places = Places(world)
    private val land = Land(world, places)
    private val traveller = Traveller(world)
    private val weather = Weather(world, traveller)
    private val sheet = PlainSheet()
    private lateinit var moon: Bitmap
    private val moonPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val disc = RectF()
    private var ambiences: List<String>? = null

    override val stillAt = 0.66f
    override val busy: Boolean get() = !world.settled || traveller.busy

    override fun start() {
        val side = 256
        moon = createBitmap(side, side)
        Canvas(moon).drawCircle(side / 2f, side / 2f, side / 2f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(art.sharp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(side.toFloat() / art.sharp.width, side.toFloat() / art.sharp.height) }) }
        })
    }

    /** Os ambientes de agora; os que já estavam ligados quando a cena nasceu entram prontos. */
    private fun follow() {
        if (live.ambiences !== ambiences) {
            val first = ambiences == null
            ambiences = live.ambiences
            world.aim(live.ambiences)
            if (first) {
                world.snap()
                traveller.snap()
            }
        }
        world.playing = live.playing || still
    }

    override fun advance(seconds: Float) {
        follow()
        world.step(seconds, passed, rate)
        traveller.step(seconds)
    }

    override fun Canvas.scene() {
        follow()
        if (!still && !ValueAnimator.areAnimatorsEnabled()) {
            live.mood.snap()
            world.snap()
            traveller.snap()
        }
        world.wide = wide
        world.top = top
        world.bottom = bottom
        world.told = at
        world.hero = if (world.landscape) wide * 0.44f else 132f
        val cover = spot(live.spots.cover)
        if (cover != null) disc.set(cover) else {
            val r = if (still) (bottom - top) * 0.24f else World.MOON
            val y = if (still) top + (bottom - top) * 0.34f else top + (bottom - top) * 0.22f
            disc.set(wide / 2 - r, y - r, wide / 2 + r, y + r)
        }
        world.moonX = disc.centerX()
        world.moonY = disc.centerY()
        world.moonR = disc.width() / 2
        val pulse = rehearsals?.song?.takeIf { it.uri == live.uri }?.pulse
        world.now.listen(pulse, story, if (still) (story.seconds * stillAt).toDouble() else live.secondsShown)
        world.compose()
        sheet.draw(this, still, wide, top, bottom) { paint(it, ownMoon = cover == null) }
    }

    /** O tranco da pancada e o balanço do 8D mexem no mundo, e não na capa, que é da tela. */
    private inline fun view(draw: () -> Unit) {
        val z = world.zoom
        brush.push()
        brush.move(wide / 2 * (1 - z) + world.shakeX, 300 * (1 - z) + world.shakeY, z, 0f)
        draw()
        brush.pop()
    }

    private fun paint(canvas: Canvas, ownMoon: Boolean) = with(world) {
        brush.canvas = canvas
        val lake = lake
        if (lake > 0.01f) brush.startMirror(lake) { deep -> ripple(deep) }
        view {
            heaven.back()
            if (this[Air.Mall] > 0.02f) places.mall(this[Air.Mall])
            if (this[Air.Storm] > 0.02f) places.colossus(this[Air.Storm])
            if (this[Air.Concert] > 0.02f) places.beams(this[Air.Concert])
        }
        // deitado, a capa fica em cima do chão, e não no céu: a roupa dela vem depois dele
        val grounded = moonY + moonR > World.WATER
        if (this[Air.Tape] > 0.02f && !grounded) places.reels(this[Air.Tape])
        view { if (deep > 0.02f && this[Air.Water] < 0.5f) heaven.whale(deep) }
        if (!grounded) heaven.moon(places)
        brush.markMirror()
        if (ownMoon) {
            moonPaint.alpha = 255
            canvas.drawBitmap(moon, null, disc, moonPaint)
        }
        if (!grounded) heaven.overMoon(places)
        view {
            heaven.clouds()
            if (this[Air.Radio] > 0.02f) places.airship(this[Air.Radio])
            heaven.flying()
            places.strike()
            if (this[Air.Round] > 0.02f) places.orbit(this[Air.Round], front = false)
            if (deep > 0.02f) land.cloudSea(deep * 0.8f)
            land.mountains()
            land.ground()
            if (deep > 0.02f) land.cloudSea(deep)
            traveller.draw(if (playing && told < 0.999f) 1f else 0f)
        }
        brush.flush()
        brush.mirrored = false
        view {
            land.front()
            if (this[Air.Concert] > 0.02f) land.crowd(this[Air.Concert])
        }
        if (lake > 0.01f) water(canvas, lake)
        if (grounded) {
            heaven.moon(places)
            heaven.overMoon(places)
        }
        view {
            if (this[Air.Round] > 0.02f) places.orbit(this[Air.Round], front = true)
            weather.draw()
        }
        weather.lens()
        if (!still) brush.box(0f, top, wide, top + 95, 0x8C08090E.toInt(), 0x08090E)
        brush.flush()
    }

    // ---- o lago do Slowed e o chão encerado do Shopping ----

    private fun ripple(deep: Float): Float {
        val clock = world.clock
        val strong = (1 + world.now.kick * 1.6f + world[Air.Rain] * 1.2f) * (1 - world[Air.Mall] * 0.75f)
        return sin(deep * 0.33f - clock * 1.5f + sin(deep * 0.11f + clock)) * (0.3f + deep / 186 * 3) * strong
    }

    private val slice = android.graphics.Rect()
    private val to = RectF()

    private fun water(canvas: Canvas, a: Float) = with(world) {
        brush.flush()
        canvas.withSave {
            clipRect(0f, World.WATER, wide, this@WorldBackdrop.bottom + 1)
            brush.drawMirror(this) {
                moonPaint.alpha = (230 * a).toInt()
                for (i in 0 until SLICES) {
                    val deep = (World.WATER - (disc.top + disc.height() * i / SLICES)) / world.brush.squash
                    slice.set(0, moon.height * i / SLICES, moon.width, moon.height * (i + 1) / SLICES)
                    val dx = brush.waveAt(deep)
                    val high = disc.height() / SLICES / world.brush.squash
                    // de cabeça para baixo: a fatia de cima da capa fica mais fundo
                    withSave {
                        translate(0f, World.WATER + deep)
                        scale(1f, -1f)
                        to.set(disc.left + dx, 0f, disc.right + dx, high + 0.3f)
                        drawBitmap(moon, slice, to, moonPaint)
                    }
                }
            }
        }
        val end = this@WorldBackdrop.bottom + 2
        brush.box(0f, World.WATER, wide, World.WATER + 104, fade(middle, 0.1f * a), fade(BG, 0.42f * a))
        brush.box(0f, World.WATER + 104, wide, World.WATER + 185, fade(BG, 0.42f * a), fade(BG, a))
        brush.box(0f, World.WATER + 185, wide, end, fade(BG, a))
        // cada batida abre um anel na água
        for (i in 0..2) {
            val v = (wrap(now.beat, 1f) + i) / (now.perSecond * rate)
            if (v < 1.9f) brush.ring(hero, World.WATER + 16, 8 + v * 66, (8 + v * 66) * 0.17f, 1.3f, fade(mix(halo, WHITE, 0.4f), (1 - v / 1.9f) * 0.5f * (0.4f + 0.6f * now.force) * a))
        }
        if (this[Air.Mall] > 0.05f) for (i in -6..6) brush.line(wide / 2 + i * 30, World.WATER, wide / 2 + i * 74, World.WATER + 150, 1f, fade(mix(low, WHITE, 0.3f), 0.16f * this[Air.Mall]))
        brush.streak(0f, World.WATER, wide, World.WATER, 1.4f, fade(mix(halo, WHITE, 0.3f), 0.75f * a))
    }

    // ---- em cima da capa ----

    /** A capa vira a lua: a sombra de um lado, o brilho em volta e o que passa na frente dela. */
    override fun DrawScope.paintOnCover(t: Float) {
        val r = size.width / 2
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val old = world[Air.Radio]
            if (old > 0.02f) drawRect(Color(0xFF967A56).copy(alpha = old), blendMode = BlendMode.Color)
        }
        if (world[Air.Vinyl] > 0.02f) drawRect(Color(0xFFFFB060).copy(alpha = 0.12f * world[Air.Vinyl]))
        drawCircle(Gradient.radialGradient(0f to Color.White.copy(alpha = 0.06f), 0.6f to Color.Transparent, 1f to Color(0f, 0f, 0.04f, 0.55f), center = Offset(r * 0.65f, r * 0.6f), radius = r * 1.62f))
        drawCircle(Color(mix(world.halo, WHITE, 0.4f + 0.3f * world.now.pulse)).copy(alpha = 0.75f), radius = r - density, style = Stroke((1.8f + world.now.pulse) * density))
        val crossing = world[Air.Round] > 0.02f || world[Air.Water] > 0.02f
        if (!crossing || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || live.spots.cover == null) return
        drawContext.canvas.nativeCanvas.withSave {
            scale(unit, unit)
            translate(r / unit - world.moonX, r / unit - world.moonY)
            brush.canvas = this
            if (world[Air.Round] > 0.02f) heaven.overMoon(places)
            if (world[Air.Water] > 0.02f) weather.shoal(world[Air.Water], front = true)
            brush.flush()
        }
    }

    private companion object {
        const val SLICES = 30
    }
}
