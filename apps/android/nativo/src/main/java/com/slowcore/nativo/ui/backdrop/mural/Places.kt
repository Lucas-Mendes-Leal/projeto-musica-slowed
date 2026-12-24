package com.slowcore.nativo.ui.backdrop.mural

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.LruCache
import androidx.core.graphics.createBitmap
import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.dim
import com.slowcore.nativo.ui.backdrop.dive.Pace
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.lerp
import com.slowcore.nativo.ui.backdrop.mural.Atelier.Companion.LEFT
import com.slowcore.nativo.ui.backdrop.mural.Atelier.Companion.LOW
import com.slowcore.nativo.ui.backdrop.mural.Atelier.Companion.RIGHT
import com.slowcore.nativo.ui.backdrop.mural.Atelier.Companion.SIDE
import com.slowcore.nativo.ui.backdrop.mural.Atelier.Companion.TOP
import com.slowcore.nativo.ui.backdrop.smooth
import com.slowcore.nativo.ui.backdrop.world.Brush
import com.slowcore.nativo.ui.backdrop.world.PI
import com.slowcore.nativo.ui.backdrop.world.Shade
import com.slowcore.nativo.ui.backdrop.world.TAU
import com.slowcore.nativo.ui.backdrop.world.chance
import com.slowcore.nativo.ui.backdrop.world.hex
import com.slowcore.nativo.ui.backdrop.world.mix
import com.slowcore.nativo.ui.backdrop.wrap
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** O que não se mexe na cena é pintado uma vez só, numa imagem do tamanho da tela, e depois apenas mostrado. */
internal class Stills(private val a: Atelier) {
    private val images = LruCache<String, Bitmap>(4)
    private val brush = Brush()
    private val place = RectF()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** Pontos da tela por ponto do ateliê. */
    var density = 1f

    fun draw(name: String, by: Float, build: (Brush) -> Unit) {
        if (by < 0.004f) return
        val width = (a.span * density).roundToInt().coerceAtLeast(1)
        val height = ((BOTTOM - a.ceiling) * density).roundToInt().coerceAtLeast(1)
        val image = images[name]?.takeIf { it.width == width && it.height == height } ?: createBitmap(width, height).also {
            images.put(name, it)
            val canvas = Canvas(it)
            canvas.scale(density, density)
            canvas.translate(-a.left, -a.ceiling)
            brush.canvas = canvas
            build(brush)
            brush.flush()
        }
        a.brush.flush()
        place.set(a.left, a.ceiling, a.right, BOTTOM)
        paint.alpha = (by * 255).roundToInt().coerceIn(0, 255)
        a.brush.canvas.drawBitmap(image, null, place, paint)
    }

    companion object {
        /** Daqui para baixo a tela já é o fundo escuro do app. */
        const val BOTTOM = 550f
    }
}

/** N7.8: onde o mural está: um lugar por velocidade. Quanto mais lenta a música, mais sozinho e escuro. */
internal class Places(private val a: Atelier, private val stills: Stills) {
    private val b = a.brush
    private val now = a.now
    private val shade = Shade()

    /** Todos os lugares que estão na cena, os que chegam por cima dos que saem. */
    fun draw(taken: Float, others: (Float) -> Unit) {
        var sum = 0f
        for (p in Pace.entries) {
            val w = a[p] * (1 - taken)
            if (w < 0.004f) continue
            sum += w
            val by = w / sum
            b.ghost(by) {
                when (p) {
                    Pace.Normal -> rooftop()
                    Pace.Slowed -> lake(by)
                    Pace.Super -> hall(by)
                    Pace.Ultra -> space(by)
                    Pace.Day -> workshop(by)
                    Pace.Sped -> party()
                    Pace.Night -> alley(by)
                }
            }
        }
        others(sum)
    }

    // ---- Normal: o alto de um prédio, do amanhecer à noite ----

    /** Os prédios de longe e os de perto: esquerda, largura, altura e as janelas (x, y, sorteio). */
    private class House(val layer: Int, val x: Float, val wide: Float, val high: Float, val windows: FloatArray)

    private var houses = emptyList<House>()
    private var housesFor = Float.NaN

    private fun build() {
        if (housesFor == a.left) return
        housesFor = a.left
        val n = (a.span / 30).toInt() + 2
        houses = List(n * 2) { k ->
            val layer = k / n
            val i = k % n
            val wide = 22 + chance(i + layer * 30) * 18
            val high = (if (layer == 0) 74 else 36) + chance(i * 3 + layer * 17) * if (layer == 0) 80 else 46
            val windows = ArrayList<Float>()
            var y = 0f
            while (y < high - 10) {
                var x = 4f
                while (x < wide - 5) {
                    windows += x
                    windows += y
                    windows += chance((i * 97 + y * 7 + x + layer).toInt())
                    x += 7
                }
                y += 9
            }
            House(layer, a.left + i * 30 - 14, wide, high, windows.toFloatArray())
        }
    }

    private fun rooftop() {
        build()
        val p = a.told
        var i = 0
        while (i < SKY.size - 2 && p > SKY[i + 1][0] / 100f) i++
        val from = SKY[i]
        val to = SKY[i + 1]
        val t = ((p - from[0] / 100f) / ((to[0] - from[0]) / 100f)).coerceIn(0f, 1f)
        val above = mix(mix(hex(from[1]), hex(to[1]), t), dim(a.second, 0.3f), 0.32f)
        val middle = mix(mix(hex(from[2]), hex(to[2]), t), dim(a.accent, 0.6f), 0.32f)
        val low = mix(mix(hex(from[3]), hex(to[3]), t), a.accent, 0.3f)
        b.box(a.left, a.ceiling, a.right, 236f, above, middle)
        b.box(a.left, 236f, a.right, 430f, middle, low)
        b.box(a.left, 430f, a.right, Stills.BOTTOM, low)
        val night = smooth(0.72f, 0.95f, p)
        val sunX = lerp(a.left - 10, a.right + 10, p)
        val sunY = 330 - sin(p * PI) * min(260f, 310 - a.ceiling)
        b.light {
            b.lamp(sunX, sunY, 150f, hex(0xFFD696), 0.7f * (1 - night))
            b.lamp(sunX, sunY, 30f, hex(0xFFF4D6), 1 - night)
            if (night > 0.01f) for (k in 0 until a.many(40)) b.spark(a.across(chance(k)), lerp(a.ceiling, 300f, chance(k + 50)), 0.7f + chance(k + 9) * 0.8f, WHITE, night * (0.4f + 0.4f * sin(a.clock * 1.3f + k)))
        }
        val cloud = mix(WHITE, low, 0.35f + 0.4f * night)
        for (k in 0 until a.many(6)) {
            val x = a.left - 80 + wrap(chance(k + 3) * (a.span + 160) + a.clock * (3 + chance(k) * 5), a.span + 160)
            val y = 50 + chance(k + 8) * 230
            for (j in 0..3) b.lamp(x + j * 17 - 26, y + sin(j * 2f) * 5, 24 + chance(k + j) * 12, cloud, 0.3f, 0.55f)
        }
        for (h in houses) {
            val wall = mix(mix(low, dim(a.second, 0.3f), 0.4f + 0.3f * h.layer), hex(0x161428), 0.35f + 0.35f * h.layer)
            b.box(h.x, 430 - h.high, h.x + h.wide, Stills.BOTTOM, wall)
            val glass = fade(hex(0xFFDC96), (0.12f + 0.75f * night) * (0.7f + 0.3f * h.layer))
            for (k in h.windows.indices step 3) if (h.windows[k + 2] < 0.25f + night * 0.35f) {
                val x = h.x + h.windows[k]
                val y = 434 - h.high + h.windows[k + 1]
                b.box(x, y, x + 3, y + 4, glass)
            }
            b.room()
        }
        // o andaime que segura a tela
        for (x in POSTS) {
            b.box(x, 52f, x + 6, 472f, hex(0x4A3428))
            b.box(x + 1, 52f, x + 2.6f, 472f, fade(hex(0x966C4C), 0.7f))
        }
        b.box(18f, 58f, 342f, 65f, hex(0x5C402E))
        b.box(18f, 58f, 342f, 60f, fade(hex(0xB07E56), 0.8f))
        for (k in 0..2) b.line(32f, LOW + 4 + k * 50, 328f, LOW + 54 + k * 50, 2.4f, fade(hex(0x4A3428), 0.8f))
    }

    // ---- Slowed: a tela sozinha num lago parado, de noite ----

    private val wave = FloatArray(2 * 2 * (WAVES + 1))
    private val veil = IntArray(2 * (WAVES + 1))
    private val mirror = Paint(Paint.FILTER_BITMAP_FLAG)

    /** A folha pintada, para o reflexo. */
    lateinit var page: Bitmap

    private fun lake(by: Float) {
        stills.draw("lago", by) { q ->
            q.box(a.left, a.ceiling, a.right, 372f, hex(0x070E1A), hex(0x162A3C))
            for (i in 0 until a.many(46)) q.spark(a.across(chance(i)), lerp(a.ceiling, 320f, chance(i + 70)), 0.5f + chance(i + 5) * 0.7f, WHITE, 0.15f + chance(i + 4) * 0.4f)
            val moon = a.right - 42
            q.light {
                q.lamp(moon, 150f, 90f, hex(0x96B4D7), 0.3f)
                q.lamp(180f, 372f, 240f, hex(0x466E8C), 0.35f, 0.3f)
            }
            q.dot(moon, 150f, 11f, hex(0xE2EAF4))
            q.dot(moon + 4, 147f, 10f, fade(hex(0x0C1624), 0.9f))
            q.drape()
            var x = a.left
            while (x <= a.right + 6) {
                q.drape(x, 366 - chance(x.toInt()) * 2 - sin(x * 0.012f) * 7, shade.of(300f, hex(0x0D1C2B), 372f, hex(0x0D1C2B)), 374f)
                x += 6
            }
            // uma casa acesa, muito longe
            q.box(a.left + 26, 360f, a.left + 35, 367f, hex(0x122230))
            q.box(a.left + 29, 362f, a.left + 32, 365f, fade(hex(0xFFCE82), 0.9f))
            q.box(a.left, 372f, a.right, Stills.BOTTOM, hex(0x1A3346), hex(0x071019))
        }
        val width = SIDE
        for (i in 0..WAVES) {
            val v = i / WAVES.toFloat()
            val y = (1 - v) * DEEP
            val push = sin(y * 0.35f - a.clock * 1.1f) * (1 + y * 0.05f) * (1 + 3 * now.kick)
            wave[i * 4] = LEFT + push
            wave[i * 4 + 1] = 372 + y
            wave[i * 4 + 2] = LEFT + width + push
            wave[i * 4 + 3] = 372 + y
            val seen = fade(WHITE, 0.6f * (1 - y / 100).coerceAtLeast(0f) * by)
            veil[i * 2] = seen
            veil[i * 2 + 1] = seen
        }
        b.flush()
        b.canvas.drawBitmapMesh(page, 1, WAVES, wave, 0, veil, 0, mirror)
        for (i in 0 until a.many(16)) {
            val x = a.left + wrap(chance(i) * a.span + a.clock * 3, a.span)
            val y = 376 + chance(i + 8) * 70
            b.line(x - 14 - chance(i) * 20, y, x + 14, y, 1f, fade(hex(0x96BED2), 0.13f))
        }
        b.light { b.lamp(a.left + 29, 376f, 12f, hex(0xFFCE82), 0.35f, 1.6f) }
        for (x in STILTS) b.box(x, LOW, x + 4, LOW + 34, hex(0x181A22))
        for (i in 0 until a.many(5)) b.lamp(a.left - 100 + wrap(chance(i + 2) * a.span + a.clock * (4 + i % 5), a.span + 200), 350 + chance(i) * 36, 90f, hex(0x7896AA), 0.13f, 0.26f)
    }

    // ---- Super Slowed: um salão abandonado ----

    private fun hall(by: Float) {
        stills.draw("salao", by) { q ->
            q.box(a.left, a.ceiling, a.right, Stills.BOTTOM, hex(0x09080D), hex(0x141016))
            val beyond = max(180 - a.left, a.right - 180)
            for (i in 0..2) for (s in SIDES) {
                // as colunas; numa tela larga, elas se repetem
                var far = 196f - i * 30
                while (far - 30 < beyond) {
                    val x = 180 + s * far
                    val w = 36f - i * 9
                    val tone = hex((34 - i * 7 shl 16) or (29 - i * 6 shl 8) or (36 - i * 7))
                    val m = x - w * 0.1f
                    q.patch(x - w / 2, a.ceiling, m, a.ceiling, x - w / 2, 430f, m, 430f, dim(tone, 0.4f), tone, dim(tone, 0.4f), tone)
                    q.patch(m, a.ceiling, x + w / 2, a.ceiling, m, 430f, x + w / 2, 430f, tone, dim(tone, 0.3f), tone, dim(tone, 0.3f))
                    far += 190
                }
            }
            for (i in 0..2) {
                q.path()
                q.arc(180f, 120f + i * 8, 190f - i * 30, 190f - i * 30, PI, TAU)
                q.wire(hex(0x1E1A22), 0.8f - i * 0.2f, 9f - i * 2)
            }
            q.light {
                val moon = fade(hex(0x788CBE), 0.07f)
                q.patch(210f, a.ceiling, 250f, a.ceiling, 20f, 430f, 150f, 430f, moon, moon, moon, moon)
            }
            q.box(a.left, 376f, a.right, 480f, hex(0x1C171D), hex(0x0A090C))
        }
        // a poeira no raio de lua
        b.light {
            for (i in 0 until 22) {
                val u = a.turn(i, 0.012f * (1 + chance(i + 2)))
                val y = u * 400
                b.spark(230 - y * 0.36f + (chance(i + 6) - 0.5f) * 90 + sin(a.clock * 0.4f + i) * 6, y, 0.9f, hex(0xBEC8E6), 0.3f * sin(u * PI))
            }
        }
    }

    /** As velas do salão se apagam ao longo da música. */
    fun candles(by: Float) = b.ghost(by) {
        val p = a.told
        for (i in 0..6) {
            val x = 18f + i * 54
            val out = smooth((i + 0.55f) / 7.4f, (i + 0.7f) / 7.4f, p)
            val high = (15 + chance(i) * 12) * (1 - 0.35f * p)
            val y = a.shelf + 4 + chance(i + 3) * 6
            b.card(x - 2.6f, y - high, x + 2.6f, y, 1.4f, dim(hex(0xB2A692), 1 - 0.6f * out))
            if (out < 1) {
                val f = 1 + sin(a.clock * 11 + i * 3) * 0.12f + 0.3f * now.pulse
                b.light {
                    b.lamp(x, y - high - 5, 40 * f, hex(0xFFAA50), 0.7f * (1 - out))
                    b.lamp(x, y - high - 4, 7f, hex(0xFFECB4), 1 - out)
                }
            } else for (j in 0..3) {
                val u = wrap(a.clock * 0.18f + j * 0.25f + chance(i), 1f)
                b.lamp(x + sin(u * 5 + i) * 4, y - high - u * 46, 5 + u * 8, hex(0x787882), 0.12f * (1 - u) * (1 - smooth(0f, 1.5f, (p - (i + 0.7f) / 7.4f) * 12)))
            }
        }
    }

    // ---- Ultra Slowed: não há folha; o artista desenha com estrelas ----

    private fun space(by: Float) {
        stills.draw("espaco", by) { q ->
            q.box(a.left, a.ceiling, a.right, 480f, hex(0x050410), hex(0x0D0922))
            q.box(a.left, 480f, a.right, Stills.BOTTOM, hex(0x0D0922))
            q.light {
                for (i in 0 until a.many(16)) {
                    val u = i / (a.many(16) - 1f)
                    q.lamp(a.across(u * 1.1f - 0.05f), 330 - u * 280 + (chance(i) - 0.5f) * 70, 60 + chance(i + 4) * 60, if (i % 2 == 1) dim(a.accent, 0.7f) else dim(a.second, 0.7f), 0.13f)
                }
            }
            for (i in 0 until a.many(190)) q.spark(a.across(chance(i)), lerp(a.ceiling, 470f, chance(i + 300)), 0.4f + chance(i + 7).pow(4) * 1.3f, mix(hex(0xFFE2C8), hex(0xBED2FF), chance(i + 1)), 0.25f + chance(i + 2) * 0.65f)
            val x = 70f
            val y = 560f
            q.light { q.lamp(x, y, 260f, a.second, 0.5f) }
            q.dot(x, y, 170f, hex(0x0A0818))
            // as faixas do planeta, cortadas na curva dele
            for (i in 0..8) {
                val up = 150f - i * 17
                val half = sqrt(max(0f, 168f * 168 - up * up))
                q.oval(x, y - up, half, 6 + chance(i) * 5, mix(dim(a.second, 0.5f), hex(0x141032), chance(i + 3)), 0.5f, -0.04f)
            }
            q.light { q.lamp(x + 40, y - 120, 110f, mix(a.accent, WHITE, 0.3f), 0.3f) }
            q.path()
            q.arc(x, y, 170f, 170f, -2.4f, -0.3f)
            q.wire(mix(a.second, WHITE, 0.5f), 0.7f, 1.4f)
        }
        b.light {
            for (i in 0 until a.many(16)) b.lamp(a.across(chance(i + 40)), lerp(a.ceiling, 440f, chance(i + 90)), 7f, WHITE, max(0f, sin(a.clock * (0.5f + chance(i)) + i * 2)).pow(4) * 0.8f)
            // no ápice, uma chuva de meteoros
            if (now.since < 1.6f) {
                val u = now.since / 1.6f
                for (i in 0..3) {
                    val x = lerp(a.left - 40, a.right + 60, u) + i * 46 - 60
                    val y = 40 + i * 52 + u * 90
                    b.line(x, y, x - 50, y - 14, 1.5f, fade(WHITE, (1 - u) * 0.8f), 0xFFFFFF)
                }
            }
        }
    }

    // ---- Daycore: a oficina de máquinas ----

    private fun workshop(by: Float) {
        stills.draw("oficina", by) { q ->
            q.box(a.left, a.ceiling, a.right, Stills.BOTTOM, hex(0x1A1E1F), hex(0x281C14))
            val row = floor((a.ceiling - 0) / 94).toInt()
            for (y in row..5) for (x in floor(a.left / 92).toInt()..(a.right / 92).toInt() + 1) {
                val i = x + y * 9 + 40
                val l = x * 92f - 4
                val t = y * 94f
                q.box(l, t, l + 90, t + 92, mix(hex(0x262E2E), hex(0x3A2C22), chance(i) * 0.7f))
                q.box(l, t, l + 90, t + 1.6f, fade(hex(0x786E60), 0.3f))
                for (k in 0..3) q.dot(l + if (k % 2 == 0) 5 else 81, t + if (k < 2) 6 else 86, 1.7f, hex(0x706050))
                if (chance(i * 5) > 0.5f) q.lamp(l + 34, t + 60, 40f, hex(0x5C2C12), 0.3f)
            }
            for ((y, w) in PIPES) {
                q.box(a.left, y, a.right, y + w * 0.3f, hex(0x5A4636), hex(0xA98158))
                q.box(a.left, y + w * 0.3f, a.right, y + w, hex(0xA98158), hex(0x2C2019))
                var x = a.left + 20
                while (x < a.right) {
                    q.card(x, y - 2, x + 9, y + w + 2, 2f, hex(0x604832))
                    x += 88
                }
            }
        }
        val beat = now.beat - floor(now.beat)
        val rest = 1 - (beat * 3.2f).coerceAtMost(1f)
        val tick = now.count + 1 - rest * rest * rest
        gear(20f, 170f, 44f, 14, tick, hex(0x805C36), 0f)
        gear(8f, 262f, 34f, 11, -tick, hex(0x5C524A), 0.2f)
        gear(346f, 238f, 50f, 16, -tick, hex(0x78522E), 0f)
        gear(350f, 140f, 32f, 10, tick, hex(0x60564C), 0.3f)
        b.light {
            b.lamp(180f, 470f, 280f, hex(0xFF7828), 0.34f + 0.3f * now.pulse, 0.5f)
            for (x in LAMPS) b.lamp(x, 96f, 70f, hex(0xFFBE6E), 0.35f)
        }
        // o relógio de pressão mede a força da música
        b.at(336f, 330f) {
            b.dot(0f, 0f, 17f, hex(0x3C2C1E))
            b.dot(0f, 0f, 14f, hex(0xECDEBE))
            for (i in 0..8) {
                val q = 2.4f + i * 0.55f
                b.line(cos(q) * 10, sin(q) * 10, cos(q) * 13, sin(q) * 13, 1.2f, hex(0x50321E))
            }
            val q = 2.4f + 4.4f * now.force + now.kick * 0.3f
            b.line(0f, 0f, cos(q) * 11, sin(q) * 11, 1.8f, hex(0xBE2818))
            b.dot(0f, 0f, 2f, hex(0x3C281E))
        }
        if (now.hitAge < 1) for (k in 0..1) for (i in 0..5) {
            val u = wrap(now.hitAge * 1.1f + i * 0.09f, 1f)
            val x = if (k == 0) 20 + u * 70 else 348 - u * 70
            b.lamp(x, (if (k == 0) 330 else 58) - u * 30 - i * 3, 8 + u * 24, hex(0xD6CEC4), 0.28f * now.force * (1 - u))
        }
    }

    private fun gear(x: Float, y: Float, r: Float, teeth: Int, tick: Float, color: Int, turn: Float) = b.at(x, y, turn = tick * TAU / teeth + turn) {
        for (k in 0..1) {
            val o = if (k == 0) 1.6f else 0f
            b.path()
            for (i in 0 until teeth * 4) {
                val q = i / (teeth * 4f) * TAU
                val far = if (i % 4 < 2) r else r * 0.86f
                b.to(cos(q) * far + o, sin(q) * far + o)
            }
            b.fill(if (k == 0) dim(color, 0.35f) else color)
        }
        for (i in 0..4) b.dot(cos(i / 5f * TAU) * r * 0.52f, sin(i / 5f * TAU) * r * 0.52f, r * 0.17f, dim(color, 0.3f))
        b.dot(0f, 0f, r * 0.24f, dim(color, 0.4f))
        b.dot(0f, 0f, r * 0.14f, mix(color, WHITE, 0.3f))
    }

    // ---- Sped Up: papel colorido, raios girando e balões ----

    private fun party() {
        val one = mix(SketchBoard.vivid(a.accent, 1.5f), hex(0xFF7896), 0.3f)
        val two = mix(SketchBoard.vivid(a.second, 1.5f), hex(0x50D2FF), 0.4f)
        b.box(a.left, a.ceiling, a.right, Stills.BOTTOM, mix(one, WHITE, 0.28f))
        val far = max(460f, a.span)
        val ray = mix(two, WHITE, 0.2f)
        val other = mix(hex(0xFFDE6E), one, 0.2f)
        for (i in 0 until 14) {
            val q = (i + a.clock * 0.24f) / 14 * TAU
            b.go(180f, 218f)
            b.to(180 + cos(q) * far, 218 + sin(q) * far)
            b.to(180 + cos(q + TAU / 28) * far, 218 + sin(q + TAU / 28) * far)
            b.fill(if (i % 2 == 1) ray else other, 0.9f)
        }
        // os pontinhos de gibi crescem na batida
        val dots = (a.span / 11).toInt() + 1
        for (y in 0..5) for (x in 0..dots) b.dot(a.left + x * 11 + y % 2 * 5.5f, 411 - y * 9.5f, (2.9f - y * 0.4f) * (1 + 0.35f * now.pulse), WHITE, 0.35f)
        for (i in 0..6) {
            val u = a.turn(i, 0.045f + chance(i + 2) * 0.04f)
            val x = (if (i % 2 == 1) 18 + chance(i) * 26 else 316 + chance(i) * 30) + sin(a.clock + i * 2) * 6
            val y = lerp(470f, -50f, u)
            val color = when (i % 4) { 0 -> one; 1 -> hex(0xFFD650); 2 -> two; else -> hex(0x82EC96) }
            val big = 1 + 0.07f * now.pulse
            b.go(x, y + 15)
            b.curve(x + 4, y + 30, x - 2, y + 44)
            b.wire(WHITE, 0.7f, 1f)
            b.oval(x, y, 12.5f * big, 15.5f * big, mix(color, WHITE, 0.05f))
            b.oval(x - 4, y - 5, 3f, 5f, WHITE, 0.6f, 0.4f)
            b.go(x - 3, y + 18)
            b.to(x + 3, y + 18)
            b.to(x, y + 14)
            b.fill(color)
        }
        for (i in 0 until a.many(30)) {
            val u = a.turn(i + 20, 0.12f + 0.1f * chance(i))
            b.at(a.across(chance(i)) + sin(a.clock * 2 + i) * 9, lerp(a.ceiling, 470f, u), turn = a.clock * 3 + i) {
                b.box(-2.4f, -1.4f, 2.6f, 1.6f, fade(when (i % 4) { 0 -> one; 1 -> two; 2 -> hex(0xFFE25A); else -> WHITE }, 0.9f))
            }
        }
    }

    // ---- Nightcore: um muro no alto da cidade, de madrugada ----

    private fun alley(by: Float) {
        stills.draw("muro", by) { q ->
            q.box(a.left, a.ceiling, a.right, TOP, hex(0x0D0A1E), hex(0x2C103C))
            for (i in 0..(a.span / 32).toInt()) {
                val x = a.left + i * 32 - 6
                val high = 20 + chance(i * 7) * 52
                q.box(x, TOP - 6 - high, x + 28, TOP + 4, hex(0x141028))
                var y = 4f
                while (y < high - 3) {
                    for (k in 0..3) {
                        val r = chance(i * 71 + y.toInt() * 5 + k)
                        if (r < 0.4f) q.box(x + 4 + k * 6, TOP - 6 - high + y, x + 6.6f + k * 6, TOP - 2.6f - high + y, fade(GLASS[(r * 7.4f).toInt().coerceAtMost(2)], 0.8f))
                    }
                    y += 7
                }
            }
            q.box(a.left, TOP - 10, a.right, Stills.BOTTOM, hex(0x15141B))
            var y = TOP - 10
            var k = 0
            while (y < Stills.BOTTOM) {
                var x = a.left - k % 2 * 19
                while (x < a.right) {
                    val i = k * 53 + (x - a.left).toInt()
                    val v = (30 + chance(i) * 17).toInt()
                    q.box(x + 1, y + 1, x + 37, y + 16, hex((v + 9 shl 16) or (v shl 8) or v + 12))
                    q.box(x + 1, y + 1, x + 37, y + 3, fade(WHITE, 0.035f))
                    for (j in 0..4) {
                        val px = x + chance(i + j * 9) * 34
                        val py = y + chance(i + j * 17) * 13
                        q.box(px, py, px + 2, py + 2, fade(0, chance(i + j * 5) * 0.26f))
                    }
                    x += 38
                }
                q.room()
                y += 17
                k++
            }
            q.box(a.left, TOP - 13, a.right, TOP - 8, hex(0x3C3254))
        }
        fun on(i: Int) = now.pulse * 0.5f + 0.55f + if (chance(floor(now.beat * 2).toInt() + i * 9) < 0.12f) -0.45f else 0f
        b.light {
            b.lamp(180f, 218f, 250f, a.accent, 0.22f + 0.2f * now.pulse)
            b.lamp(20f, 200f, 110f, hex(0xFF3CAA), 0.4f * on(1))
            b.lamp(344f, 250f, 110f, hex(0x3CC8FF), 0.4f * on(2))
            b.go(22f, 196f)
            b.bend(4f, 176f, 6f, 160f, 22f, 172f)
            b.bend(38f, 160f, 40f, 176f, 22f, 196f)
            tube(hex(0xFF46B4), on(1))
            b.go(26f, 232f)
            b.to(14f, 256f)
            b.to(26f, 254f)
            b.to(18f, 280f)
            tube(hex(0xFFDC5A), on(3))
            b.path()
            for (i in 0..10) {
                val q = -1.57f + i / 10f * TAU
                val r = if (i % 2 == 1) 6 else 14
                b.to(339 + cos(q) * r, 160 + sin(q) * r)
            }
            tube(hex(0x46DCFF), on(2))
            for (i in 0..2) {
                b.go(331f, 214f + i * 16)
                b.to(339f, 222f + i * 16)
                b.to(347f, 214f + i * 16)
                tube(hex(0x96FFAA), on(4))
            }
        }
        // o trem passa a cada 16 batidas
        val x0 = lerp(a.right + 60, a.left - 560, wrap(now.beat / 16, 1f) * 2.2f - 0.6f)
        val rail = a.shelf + 4
        b.box(a.left, rail, a.right, rail + 8, hex(0x0C0A14))
        if (x0 < a.right && x0 + 528 > a.left) {
            for (c in 0..3) {
                val x = x0 + c * 132
                b.card(x, rail - 28, x + 127, rail, 5f, hex(0x221E38))
                for (i in 0..5) b.card(x + 8 + i * 19.5f, rail - 23, x + 22 + i * 19.5f, rail - 13, 2f, hex(0xFFE2A0), 0.95f)
                b.box(x, rail - 8, x + 127, rail - 6, a.accent)
            }
            b.light { for (c in 0..3) b.lamp(x0 + c * 132 + 64, rail - 18, 84f, hex(0xFFD28C), 0.24f, 0.4f) }
        }
    }

    /** Um tubo de neon pelo caminho desenhado agora. */
    private fun tube(color: Int, by: Float) {
        b.wire(color, by * 0.35f, 7f)
        b.wire(mix(color, WHITE, 0.6f), by, 2f)
    }

    private companion object {
        val SIDES = floatArrayOf(-1f, 1f)
        val POSTS = floatArrayOf(LEFT - 15, RIGHT + 9)
        val STILTS = floatArrayOf(LEFT + 16, RIGHT - 19)
        val LAMPS = floatArrayOf(16f, 344f)
        val PIPES = listOf(22f to 15f, 46f to 8f)
        val GLASS = intArrayOf(hex(0xFF78C8), hex(0x78DCFF), hex(0xFFD682))

        /** O reflexo no lago: em quantas ondas, e até que fundura. */
        const val WAVES = 40
        const val DEEP = 123.6f

        /** O céu em cima, no meio e no horizonte, ao longo da música (em centésimos). */
        val SKY = listOf(
            intArrayOf(0, 0x1C1C40, 0x5A3F70, 0xDD8F7C),
            intArrayOf(30, 0x285489, 0x5F97BD, 0xF0DCAE),
            intArrayOf(60, 0x33205A, 0xB04A5C, 0xFF9A4A),
            intArrayOf(78, 0x12132F, 0x352C60, 0x97507F),
            intArrayOf(100, 0x04060E, 0x0B1226, 0x2A3866),
        )
    }
}
