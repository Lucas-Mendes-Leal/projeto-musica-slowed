package com.slowcore.nativo.ui.backdrop.dive

import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.dim
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.lerp
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.smooth
import com.slowcore.nativo.ui.backdrop.world.PI
import com.slowcore.nativo.ui.backdrop.world.TAU
import com.slowcore.nativo.ui.backdrop.world.chance
import com.slowcore.nativo.ui.backdrop.world.hex
import com.slowcore.nativo.ui.backdrop.world.mix
import com.slowcore.nativo.ui.backdrop.wrap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** N7.7: a profundeza das músicas lentas: o escuro que fecha, a última luz, o que passa atrás e, no Ultra Slowed, o espaço. */
internal class Abyss(private val sea: Sea, private val water: Water) {
    private val b = sea.brush
    private val now = sea.now

    private val colors = IntArray(80 * 200)

    /** Só existe o que a lanterna, a batida ou um raio alcançam. */
    fun darkness() = with(sea) {
        if (abyss < 0.02f) return@with
        val from = top - 20
        val high = 500 - from
        val cell = if (landscape) 15f else 11f
        val across = ceil((wide + 40) / cell).toInt()
        val rows = ceil(high / cell).toInt()
        for (j in 0..rows) for (i in 0..across) colors[j * (across + 1) + i] = fade(NIGHT, darkAt(i * cell - 20, from + j * cell))
        b.sheet(-20f, from, cell, across, rows, colors)
    }

    /** A superfície vira uma janelinha lá no alto e some. */
    fun lastLight(a: Float) = with(sea) {
        val s = this[Pace.Super]
        val t = smooth(0f, 0.7f, told * (1 + s * 1.1f) + 0.12f * s)
        val r = lerp(210f, 9f, t.pow(0.6f))
        val k = a * smooth(90f, 420f, down) * (1 - smooth(0.62f - 0.3f * s, 0.9f - 0.42f * s, told)) * (1 - this[Air.Storm]) * (1 - this[Air.Mall])
        if (k < 0.02f) return@with
        val x0 = middle - (x - middle) * 0.1f
        val y0 = lerp(up(20f), up(64f), t)
        b.light {
            b.lamp(x0, y0, r * 3.2f, hex(0x5AAAD2), 0.36f * k)
            b.lamp(x0, y0, r * 1.2f, hex(0xBEEBFA), 0.75f * k)
            for (i in 0..2) b.ring(x0, y0, r * (0.5f + i * 0.22f) * (1 + 0.05f * sin(clock * 0.9f + i)), r * (0.2f + i * 0.09f), 1f, fade(hex(0xD7F5FF), k * 0.4f * t))
        }
    }

    // ---- o desconhecido ----

    private var eyeX = -99f
    private var eyeY = 0f
    private var seen = 0f
    private val bx = FloatArray(BONES + 1)
    private val by = FloatArray(BONES + 1)
    private val br = FloatArray(BONES + 1)

    fun forget() {
        seen = 0f
    }

    /** Algo enorme passa atrás. No escuro quase não se vê; no ápice a luz mostra o tamanho. */
    fun giant(a: Float) = with(sea) {
        val far = this[Pace.Super]
        val t = clock * 0.022f + 0.22f
        val u = wrap(t, 1f)
        val n = floor(t).toInt()
        val d = if (n % 2 == 1) 1f else -1f
        val here = a * smooth(0.18f, 0.34f, told)
        if (here < 0.02f || n % 3 == 2 && far < 0.5f) return@with
        val size = 1 + 0.55f * far
        val x0 = if (d > 0) lerp(-420f, wide + 420, u) else lerp(wide + 420, -420f, u)
        val y0 = level + 28 + chance(n) * 60 + 34 * far
        val color = mix(dim(above, 0.22f), hex(0x010308), 0.35f)
        // a água atrás dele clareia só um fio, para o vulto aparecer
        b.light { b.lamp(x0, y0 - 20, 330 * size, mix(above, hex(0x3C6EBE), 0.6f * far), (0.13f + (0.5f + 0.4f * far) * now.burst + 0.12f * now.force) * here, 0.5f) }
        for (i in 0..BONES) {
            val q = i / BONES.toFloat()
            bx[i] = x0 - d * (q * 620 - 250) * size
            by[i] = y0 + sin(clock * 0.5f - q * 5) * 26 * q - sin(q * 3) * 18
            br[i] = size * if (q < 0.17f) 54 * sqrt(1 - (1 - q / 0.17f) * (1 - q / 0.17f) * 0.97f) else lerp(54f, 2f, smooth(0f, 1f, (q - 0.17f) / 0.83f).pow(0.8f))
        }
        val tone = fade(color, here)
        b.begin()
        b.row(bx[0] + d * 14 * size, by[0] + 3, bx[0] + d * 14 * size, by[0] + 5, tone, tone)
        for (i in 0..BONES) b.row(bx[i], by[i] - br[i], bx[i], by[i] + br[i] * 0.8f, tone, tone, 12f, 7f) // um vulto, sem contorno certo
        fin(13, 110f, 1f, d, tone)
        fin(17, 64f, -1f, d, tone)
        fin(30, 54f, 1f, d, tone)
        fin(36, 36f, -1f, d, tone)
        val tx = bx[BONES]
        val ty = by[BONES]
        b.go(tx + d * 24, ty)
        b.curve(tx - d * 20, ty - 14, tx - d * 62, ty - 52)
        b.curve(tx - d * 30, ty, tx - d * 62, ty + 46)
        b.curve(tx - d * 20, ty + 12, tx + d * 24, ty)
        b.fill(tone or (0xFF shl 24), here)
        eyeX = bx[5]
        eyeY = by[5] - 10
        seen = here
    }

    private fun fin(i: Int, long: Float, s: Float, d: Float, tone: Int) {
        val x = bx[i]
        val y = by[i]
        val r = br[i]
        val w = sin(sea.clock * 0.6f + i) * 14
        b.go(x + d * 24, y + s * r * 0.6f)
        b.curve(x - d * long * 0.3f, y + s * (r + long * 0.5f), x - d * long, y + s * (r + long * 0.72f) + w)
        b.curve(x - d * long * 0.45f, y + s * (r + long * 0.2f), x - d * 28, y + s * r * 0.6f)
        b.fill(tone or (0xFF shl 24), (tone ushr 24) / 255f)
    }

    /** O olho dele abre devagar, por cima do escuro, só nas partes calmas do fundo. */
    fun eye() = with(sea) {
        val far = this[Pace.Super]
        val o = seen * smooth(0.35f, 0.6f, told) * smooth(0.1f - 0.7f * far, 0.7f - 0.5f * far, sin(clock * 0.37f + 1)) * (1 - 0.6f * now.quick)
        if (o < 0.03f || eyeX < -30 || eyeX > wide + 30) return@with
        val size = 1 + 0.5f * far
        b.lamp(eyeX, eyeY, 34f, mix(accent, hex(0xAADCC8), 0.5f), 0.5f * o)
        b.oval(eyeX, eyeY, 8 * size, 5.4f * o * size, mix(accent, hex(0xDCF0D2), 0.6f), 0.75f * o)
        b.oval(eyeX + ((x - eyeX) / 60).coerceIn(-1f, 1f) * 3, eyeY, 1.7f, 4.6f * o, hex(0x020408), o)
    }

    // ---- Super Slowed: o último trecho do mar ----

    /** A neve vira estrela, e uma água-viva enorme, longe, é a lua: só acende na batida. */
    fun verge(a: Float) = with(sea) {
        val far = smooth(0.12f, 0.5f, told)
        val many = 0.25f + 0.6f * smooth(0.3f, 0.95f, told)
        for (i in 0 until STARS) {
            if (chance(i * 11 + 9) >= many) continue
            val s = size(i)
            b.spark(wrap(chance(i * 3) * wide + drift(0.06f * s), wide), top + wrap(chance(i * 5 + 1) * 500 - clock * 2.4f * s - down * 0.06f, 500 - top), s * 0.8f, hex(0xCDDEFF), a * far * (0.2f + 0.5f * abs(sin(clock * 0.4f + i * 1.7f))))
        }
        val m = a * smooth(0.06f, 0.26f, told)
        val shine = 0.1f + 0.55f * now.pulse * now.force + 0.7f * now.burst
        water.medusa(wide * 0.655f + sin(clock * 0.11f) * 34 + drift(0.08f), up(186f) + sin(clock * 0.17f) * 14, 2.1f, mix(mix(accent, hex(0x7896FF), 0.7f), above, 0.25f), 1f, shine, m * (0.2f + 0.55f * shine))
    }

    private fun size(i: Int) = 0.35f + chance(i * 7 + 2) * 1.1f

    // ---- Ultra Slowed: o mar acabou ----

    private val whale = FloatArray(28)

    fun cosmos(a: Float) = with(sea) {
        val t = clock
        b.light { for (i in 0 until 5) b.lamp(wide * (0.17f + chance(i) * 0.7f) + drift(0.03f), up(70f + i * 84) + sin(t * 0.1f + i) * 10, 150f, if (i % 2 == 1) mix(accent, hex(0x5A32C8), 0.5f) else mix(second, hex(0x1E46BE), 0.6f), 0.28f * a * (0.7f + 0.5f * lit), 0.62f) }
        for (i in 0 until (STARS * wide / 360).toInt()) {
            val s = size(i)
            b.spark(wrap(chance(i * 3) * wide + drift(0.05f * s), wide), top + wrap(chance(i * 5 + 1) * 500 - t * 1.2f * s - down * 0.03f, 500 - top), s * 0.9f, WHITE, a * (0.35f + 0.65f * abs(sin(t * 0.5f + i * 1.7f))) * (0.7f + 0.5f * now.pulse))
        }
        // o sol negro respira com o grave
        val x0 = wide * 0.728f + drift(0.1f)
        val y0 = up(196f)
        val r = 39 + 4 * now.pulse + 5 * now.burst
        val gold = mix(accent, hex(0xFFD6A0), 0.55f)
        b.light {
            b.lamp(x0, y0, r * 3, mix(accent, hex(0xFFAA6E), 0.5f), 0.6f * a)
            b.at(x0, y0, turn = -0.32f) { for (i in 0 until 4) b.ring(0f, 0f, r * (1.55f + i * 0.24f), r * (0.36f + i * 0.06f), 3.6f - i * 0.6f, fade(gold, a * (0.75f - i * 0.16f))) }
        }
        b.dot(x0, y0, r, hex(0x010106), a)
        b.ring(x0, y0, r + 1, r + 1, 1.6f, fade(hex(0xFFE8C8), a * (0.7f + 0.3f * now.pulse)))
        b.at(x0, y0, turn = -0.32f) {
            b.path()
            b.arc(0f, 0f, r * 1.62f, r * 0.4f, 0.1f, PI - 0.1f)
            b.wire(gold, a, 3f)
        }
        // a baleia de estrelas atravessa
        val f = sin(t * 0.8f) * 9
        val px = WHALE
        b.at(lerp(wide + 190, -230f, wrap(t * 0.017f + 0.3f, 1f)), up(338f) + sin(t * 0.3f) * 12, 1.25f) {
            water.whaleShape(f)
            b.fill(hex(0x465AC8), 0.13f * a)
            for (i in 0 until 14) {
                whale[i * 2] = px[i * 2]
                whale[i * 2 + 1] = px[i * 2 + 1] + f * FLAP[i]
            }
            b.path()
            for (i in 0..14) b.to(whale[i % 14 * 2], whale[i % 14 * 2 + 1])
            b.wire(hex(0xAAC8FF), 0.55f * a, 0.9f)
            b.go(-20f, -34f)
            b.to(4f, 30f)
            b.to(34f, -22f)
            b.to(60f, 18f)
            b.wire(hex(0xAAC8FF), 0.5f * a, 0.9f)
            b.go(-26f, 24f)
            b.to(-2f, 56 + f * 0.5f)
            b.to(4f, 30f)
            b.wire(hex(0xAAC8FF), 0.5f * a, 0.9f)
            for (i in 0 until 14) {
                b.lamp(whale[i * 2], whale[i * 2 + 1], 9 + 5 * now.pulse, hex(0xBED7FF), 0.8f * a)
                b.dot(whale[i * 2], whale[i * 2 + 1], 1.3f + chance(i), WHITE, a)
            }
            b.lamp(-62f, -6f, 8f, hex(0xFFE6B4), a)
        }
    }

    // ---- o ápice ----

    /** A luz explode do mergulhador e corre pelas paredes, acendendo tudo que toca. */
    fun apex() = with(sea) {
        val tone = mix(accent, WHITE, 0.5f)
        if (now.hold > 0.02f) for (i in 0 until 16) {
            val u = wrap(chance(i) + clock * 1.1f, 1f)
            val q = chance(i + 9) * TAU
            val r = lerp(130f, 16f, u)
            b.lamp(x + cos(q) * r, y + sin(q) * r, 7f, tone, now.hold * u)
        }
        val v = now.burst
        if (v < 0.02f) return@with
        val wave = now.since * 150
        b.light {
            b.lamp(x, y, 120 + 80 * v, mix(accent, WHITE, 0.4f), 0.55f * v)
            for (k in 0..1) if (wave - k * 34 > 1) b.ring(x, y, wave - k * 34, wave - k * 34, 5 * v + 0.5f, fade(tone, v * 0.6f))
            for (i in 0 until 26) {
                val q = i / 26f * TAU + now.drop
                val r = 30 + (1 - kotlin.math.exp(-now.since * 1.4f)) * (90 + 90 * chance(i + now.drop))
                val px = x + cos(q) * r
                val py = y + sin(q) * r - now.since * 12
                b.lamp(px, py, 10 * v + 2, if (i % 2 == 1) accent else second, v)
                b.spark(px, py, 1.8f * v, WHITE, v)
            }
        }
    }

    private companion object {
        val NIGHT = hex(0x02040B)
        const val BONES = 52
        const val STARS = 120
        val WHALE = floatArrayOf(-92f, 2f, -66f, -26f, -20f, -34f, 34f, -22f, 74f, -10f, 112f, 0f, 142f, -17f, 132f, 0f, 144f, 15f, 110f, 6f, 60f, 18f, 4f, 30f, -50f, 27f, -80f, 14f)
        val FLAP = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0.6f, 1f, 1f, 1f, 0.6f, 0f, 0f, 0f, 0f)
    }
}
