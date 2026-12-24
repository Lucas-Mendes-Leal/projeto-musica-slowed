package com.slowcore.nativo.ui.backdrop.mural

import com.slowcore.nativo.ui.backdrop.WHITE
import com.slowcore.nativo.ui.backdrop.dim
import com.slowcore.nativo.ui.backdrop.dive.Pace
import com.slowcore.nativo.ui.backdrop.fade
import com.slowcore.nativo.ui.backdrop.lerp
import com.slowcore.nativo.ui.backdrop.performer.Air
import com.slowcore.nativo.ui.backdrop.world.PI
import com.slowcore.nativo.ui.backdrop.world.TAU
import com.slowcore.nativo.ui.backdrop.world.chance
import com.slowcore.nativo.ui.backdrop.world.hex
import com.slowcore.nativo.ui.backdrop.world.mix
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** N7.8: o artista, um boneco articulado de madeira visto de costas, num balanço na frente do mural. A roupa muda com a velocidade e a ferramenta, com o material. */
internal class Artist(private val a: Atelier) {
    private val b = a.brush
    private val now = a.now

    /** Só a sombra dele na parede. */
    private var shadow = false

    private fun c(color: Int) = if (shadow) SHADOW else color

    private fun limb(x1: Float, y1: Float, x2: Float, y2: Float, w: Float, color: Int, by: Float = 1f) {
        if (by < 0.02f) return
        b.limb(w + 1.7f, fade(c(dim(color, 0.42f)), by), x1, y1, x2, y2)
        b.limb(w, fade(c(color), by), x1, y1, x2, y2)
        if (shadow) return
        val far = hypot(x2 - x1, y2 - y1).coerceAtLeast(0.01f)
        val nx = -(y2 - y1) / far
        val ny = (x2 - x1) / far
        val s = (if (nx + ny * 1.2f < 0) 1 else -1) * w * 0.22f
        b.line(x1 + nx * s, y1 + ny * s, x2 + nx * s, y2 + ny * s, w * 0.26f, fade(mix(color, WHITE, 0.42f), by * 0.75f))
    }

    private fun ball(x: Float, y: Float, r: Float, color: Int, ry: Float = r, turn: Float = 0f) {
        b.oval(x, y, r + 0.9f, ry + 0.9f, c(dim(color, 0.42f)), 1f, turn)
        b.oval(x, y, r, ry, c(color), 1f, turn)
        if (!shadow) b.oval(x - r * 0.28f, y - ry * 0.32f, r * 0.42f, ry * 0.36f, mix(color, WHITE, 0.5f), 0.7f, turn)
    }

    private var kneeX = 0f
    private var kneeY = 0f
    private var endX = 0f
    private var endY = 0f

    /** O cotovelo ou o joelho entre dois pontos, com ossos de [long]. */
    private fun joint(x1: Float, y1: Float, x2: Float, y2: Float, long: Float, way: Float) {
        val dx = x2 - x1
        val dy = y2 - y1
        val d = hypot(dx, dy).coerceAtLeast(0.01f)
        val q = min(d, 2 * long * 0.985f)
        val h = sqrt(max(0f, long * long - q * q / 4)) * way
        kneeX = x1 + dx / d * q / 2 - dy / d * h
        kneeY = y1 + dy / d * q / 2 + dx / d * h
        endX = x1 + dx / d * q
        endY = y1 + dy / d * q
    }

    // ---- o corpo ----

    private var hipX = 0f
    private var hipY = 0f
    private var tiltSin = 0f
    private var tiltCos = 1f

    /** Um lugar nas costas: [up] a partir do quadril e [off] para o lado. */
    private fun px(up: Float, off: Float = 0f) = hipX + tiltSin * up + tiltCos * off
    private fun py(up: Float, off: Float = 0f) = hipY - tiltCos * up + tiltSin * off
    private fun go(up: Float, off: Float) = b.go(px(up, off), py(up, off))
    private fun to(up: Float, off: Float) = b.to(px(up, off), py(up, off))

    /** Uma peça de roupa nas costas. */
    private fun cloth(color: Int, by: Float, high: Float, top: Float, low: Float, bottom: Float) {
        go(high, -top)
        to(high, top)
        to(low, bottom)
        to(low, -bottom)
        b.fill(c(color), by)
    }

    /** De costas para nós; a origem é o meio da tábua, e [tx], [ty] é onde está a ponta do pincel. */
    private fun body(tx: Float, ty: Float, side: Float) {
        var bone = 0
        var knob = 0
        var sum = 0f
        for (p in Pace.entries) if (a[p] > 0.003f) {
            sum += a[p]
            bone = mix(LOOKS[p.ordinal][0], bone, 1 - a[p] / sum)
            knob = mix(LOOKS[p.ordinal][1], knob, 1 - a[p] / sum)
        }
        val sit = a.sit
        val clock = a.clock
        val step = sin(now.beat * PI)
        val lively = a[Pace.Sped] + a[Pace.Night]
        val float = a[Pace.Ultra] > 0.5f
        val hop = if (sit > 0.5f) 0f else lively * abs(step) * (2 + 4 * now.force)
        hipX = step * (0.6f + 2.2f * now.force) * (1 + lively * 0.6f) * (1 - sit * 0.7f) + sin(clock * 0.8f) * 0.8f
        hipY = lerp(-24 + (now.pulse * 3 + now.hold * 6) * (1 - sit) - hop, -5f, sit)
        val hx = hipX
        val hy = hipY
        val reach = ((tx - hx) / 90).coerceIn(-1f, 1f)
        val tilt = reach * 0.2f + now.hold * side * 0.12f + step * 0.04f * (1 + now.force)
        tiltSin = sin(tilt)
        tiltCos = cos(tilt)
        for (s in SIDES) {
            if (sit > 0.5f && !float) {
                val fx = s * 6 + sin(clock * 1.1f + s) * 2.4f
                val fy = 16 + cos(clock * 1.1f + s) * 1.4f
                limb(hx + s * 3, hy + 1, s * 6.4f, 1f, 5f, bone)
                limb(s * 6.4f, 2f, fx, fy - 2, 4.4f, bone)
                b.oval(fx + s * 0.6f, fy, 3.6f, 2.2f, c(knob))
                continue
            }
            if (float) {
                val q = clock * 0.9f + s
                joint(hx + s * 3.2f, hy, hx + s * 4 + sin(q) * 4 - reach * 9, hy + 22 + cos(q) * 2, 12.6f, s * 0.9f)
            } else {
                val lifted = hop > 0 && (now.count % 2 != 0) == (s < 0)
                joint(hx + s * 3.2f, hy, s * (if (lifted) 9 else 7), -1 - hop * 0.9f, 12.6f, -s * 0.9f)
            }
            limb(hx + s * 3.2f, hy, kneeX, kneeY, 5.2f, bone)
            limb(kneeX, kneeY, endX, endY, 4.4f, bone)
            ball(kneeX, kneeY, 2.2f, knob)
            b.oval(endX + s * 1.4f, endY + 0.4f, 4.2f, 2.2f, c(dim(knob, 0.8f)))
        }
        val wind = -a.speed * 0.05f + a[Air.Storm] * 9 + sin(clock * 2.1f) * 1.6f
        val cape = a[Pace.Super]
        if (cape > 0.02f) {
            go(23f, -7f)
            to(23f, 7f)
            b.curve(hx + 13 + wind, hy - 4, hx + 11 + wind * 1.4f, hy + lerp(20f, 8f, sit))
            b.curve(hx + wind, hy + lerp(23f, 11f, sit), hx - 11 + wind * 1.4f, hy + lerp(20f, 8f, sit))
            b.curve(hx - 13 + wind, hy - 4, px(23f, -7f), py(23f, -7f))
            b.fill(c(hex(0x1E1922)), cape)
        }
        // quadril, cintura e peito
        ball(hx, hy - 1, 5.6f, bone, 4.6f, tilt)
        ball(px(6f), py(6f), 3f, knob)
        b.oval(px(13f), py(13f), 8.6f, 8.2f, c(dim(bone, 0.42f)), 1f, tilt)
        b.oval(px(13f), py(13f), 7.7f, 7.3f, c(bone), 1f, tilt)
        if (!shadow) b.oval(px(15.5f, -2.6f), py(15.5f, -2.6f), 3f, 3.4f, mix(bone, WHITE, 0.45f), 0.6f, tilt)
        clothes()
        arms(tx, ty, side, bone, knob)
        // a cabeça olha para onde pinta e acompanha o compasso
        val far = hypot(tx - px(18f), ty - py(18f)).coerceAtLeast(1f)
        val turn = tilt + ((tx - px(18f)) / far * 0.35f).coerceIn(-0.35f, 0.35f) + step * 0.1f * (0.4f + now.force)
        val nx = px(23f)
        val ny = py(23f)
        limb(px(19f), py(19f), nx, ny, 2.6f, knob)
        val lean = (tilt + turn) / 2
        val headX = nx + sin(lean) * 7
        val headY = ny - cos(lean) * 7
        ball(headX, headY, 5.8f, bone, 7.4f, turn)
        b.at(headX, headY, turn = turn) { hat() }
        val scarf = a[Pace.Slowed]
        if (scarf > 0.02f && !shadow) {
            val sx = px(20.5f)
            val sy = py(20.5f)
            b.oval(sx, sy, 6f, 2.7f, mix(a.accent, hex(0x5A6082), 0.3f), scarf, tilt)
            b.go(sx + side * 3, sy + 1)
            b.curve(sx + side * 9 + wind, sy + 6, sx + side * 13 + wind * 2.2f, sy + 12 + sin(clock * 1.4f) * 2.4f)
            b.wire(mix(a.accent, hex(0x464C6E), 0.35f), scarf, 3.4f)
        }
    }

    private fun clothes() {
        if (a[Pace.Normal] > 0.02f) cloth(hex(0x486096), a[Pace.Normal] * 0.95f, 19f, 6f, -5f, 8f)
        val day = a[Pace.Day]
        if (day > 0.02f) {
            for (o in SIDES) limb(px(8f, o * 3.4f), py(8f, o * 3.4f), px(18f, o * 3.4f), py(18f, o * 3.4f), 5f, hex(0x96622E), day)
            ball(px(13f), py(13f), 2.6f, hex(0xE6BE6E))
        }
        val space = a[Pace.Ultra]
        if (space > 0.02f) {
            cloth(hex(0xA8B4CE), space, 20f, 6f, 5f, 6f)
            if (!shadow) b.light { b.lamp(px(4f), py(4f), 12f, hex(0x78BEFF), space * (0.35f + 0.5f * now.pulse)) }
        }
        val night = a[Pace.Night]
        if (night > 0.02f) {
            cloth(hex(0x1A162C), night, 21f, 8f, 1f, 8f)
            if (!shadow) b.light {
                go(16f, -6f)
                to(10f, 0f)
                to(16f, 6f)
                b.wire(a.accent, night * (0.5f + 0.5f * now.pulse), 1.4f)
            }
        }
        val fast = a[Pace.Sped]
        if (fast > 0.02f) {
            cloth(hex(0xFF5C78), fast, 20f, 7f, 2f, 7f)
            // as canetinhas de reserva, nas costas
            if (!shadow) for (i in 0 until 4) limb(px(19f, -4.5f + i * 3), py(19f, -4.5f + i * 3), px(27f, -6f + i * 4), py(27f, -6f + i * 4), 2f, if (i == 3) a.accent else PENS[i], fast)
        }
    }

    private fun arms(tx: Float, ty: Float, side: Float, bone: Int, knob: Int) {
        val sx = px(18f)
        val sy = py(18f)
        val d = hypot(tx - sx, ty - sy).coerceAtLeast(1f)
        val ux = (tx - sx) / d
        val uy = (ty - sy) / d
        val way = if (ux >= 0) 1f else -1f
        val hold = min(20f, d * 0.6f)
        val gx = sx + ux * 6 - uy * side * 3
        val gy = sy + uy * 6 + 4 + ux * side * 3
        val farX = px(18f, -8 * way)
        val farY = py(18f, -8 * way)
        joint(farX, farY, gx, gy, 10.5f, -way)
        val shade = dim(bone, 0.86f)
        limb(farX, farY, kneeX, kneeY, 4.2f, shade)
        limb(kneeX, kneeY, endX, endY, 3.6f, shade)
        tool(gx, gy, tx, ty, ux, uy)
        val nearX = px(18f, 8 * way)
        val nearY = py(18f, 8 * way)
        joint(nearX, nearY, sx + ux * hold, sy + uy * hold, 11.5f, way)
        ball(nearX, nearY, 3.2f, knob)
        limb(nearX, nearY, kneeX, kneeY, 4.4f, bone)
        limb(kneeX, kneeY, endX, endY, 3.8f, bone)
        ball(kneeX, kneeY, 1.9f, knob)
        ball(endX, endY, 2.5f, mix(bone, WHITE, 0.12f))
    }

    /** O que ele usa na cabeça. */
    private fun hat() {
        val calm = a[Pace.Normal]
        if (calm > 0.02f) {
            b.oval(1f, -5.6f, 8f, 3.4f, c(hex(0x962830)), calm, -0.12f)
            b.oval(-1.4f, -6.8f, 1f, 1f, c(hex(0x6E1A22)), calm)
        }
        if (a[Pace.Super] > 0.02f) {
            b.go(-8f, 8f)
            b.curve(-9.5f, -10f, 1f, -11.5f)
            b.curve(9.5f, -9f, 8f, 8f)
            b.fill(c(hex(0x26202A)), a[Pace.Super])
        }
        val space = a[Pace.Ultra]
        if (space > 0.02f) {
            b.oval(0f, 0f, 10f, 10.4f, c(hex(0xAACDFF)), 0.26f * space)
            b.path()
            b.arc(0f, 0f, 10f, 10f, 0f, TAU)
            b.wire(c(WHITE), 0.8f * space, 1f)
            b.path()
            b.arc(0f, 0f, 7.4f, 7.4f, 3.6f, 4.5f)
            b.wire(c(WHITE), 0.9f * space, 1.8f)
        }
        val day = a[Pace.Day]
        if (day > 0.02f) {
            b.oval(0f, 0f, 8.6f, 9f, c(hex(0x5C3C1E)), day)
            b.oval(0f, 0f, 7.6f, 8f, c(hex(0xC88E46)), day)
            b.go(-7.6f, 1f)
            b.to(7.6f, 1f)
            b.wire(c(hex(0x5C3C1E)), day, 1.2f)
            for (i in 0 until 6) b.dot(-6 + i * 2.4f, 3.2f, 0.7f, c(hex(0xFAD696)), day)
            limb(5f, 2f, 9f, 8f, 2.4f, hex(0x503C30), day)
        }
        val fast = a[Pace.Sped]
        if (fast > 0.02f) {
            b.go(-6.6f, -2f)
            b.curve(-6f, -9.6f, 0f, -9.4f)
            b.curve(6f, -9.6f, 6.6f, -2f)
            b.fill(c(hex(0x50C8FF)), fast)
            for (s in SIDES) limb(s * 7.4f, -1f, s * 7.4f, 3f, 3.4f, hex(0xFFF0FA), fast)
            b.path()
            b.arc(0f, -1f, 8f, 8f, PI, TAU)
            b.wire(c(hex(0xFFF0FA)), fast, 1.8f)
        }
        val night = a[Pace.Night]
        if (night > 0.02f) {
            b.go(-7.6f, 8f)
            b.curve(-9f, -9.6f, 0f, -10.4f)
            b.curve(9f, -9.6f, 7.6f, 8f)
            b.fill(c(hex(0x1E1A32)), night)
            if (!shadow) b.light {
                b.path()
                b.arc(0f, -1f, 8f, 8f, 3.6f, 5.9f)
                b.wire(a.second, night * 0.8f, 1.1f)
            }
        }
    }

    // ---- a ferramenta ----

    /** O cabo estica até a ponta. */
    private fun tool(x: Float, y: Float, tx: Float, ty: Float, ux: Float, uy: Float) {
        limb(x - ux * 9, y - uy * 9, tx - ux * 10, ty - uy * 10, 2.2f, SHAFTS[a.material.ordinal])
        if (shadow) return
        val turn = atan2(ty - y, tx - x)
        b.at(tx, ty, turn = turn) {
            when (a.material) {
                Material.Oil, Material.Watercolor -> brush()
                Material.Charcoal -> {
                    b.box(-14f, -2.8f, -8f, 2.8f, hex(0x463E3C))
                    four(-9f, -2f, -1f, -1.6f, 0f, 1.4f, -9f, 2f, hex(0xECE6DE))
                }
                Material.Stars -> wand()
                Material.Copper -> torch()
                Material.Marker -> marker()
                Material.Spray -> can(turn)
            }
        }
    }

    private fun four(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, color: Int, by: Float = 1f) {
        b.go(x0, y0)
        b.to(x1, y1)
        b.to(x2, y2)
        b.to(x3, y3)
        b.fill(color, by)
    }

    private fun brush() {
        four(-16f, -2.6f, -9f, -3.4f, -9f, 3.4f, -16f, 2.6f, hex(0xBEC4CE))
        b.go(-9f, -3.6f)
        b.curve(-3f, -4.6f, 1f, 0f)
        b.curve(-3f, 4.6f, -9f, 3.6f)
        b.fill(a.ink)
        b.go(-8f, -2.4f)
        b.curve(-4f, -3f, -1f, -0.6f)
        b.to(-7f, -0.8f)
        b.fill(mix(a.ink, WHITE, 0.5f), 0.6f)
    }

    private fun wand() = b.light {
        val v = 0.7f + 0.5f * now.pulse
        b.lamp(0f, 0f, 34 * v, a.accent, 0.8f)
        b.lamp(0f, 0f, 14f, WHITE, 1f)
        for (i in 0 until 4) {
            val q = i * PI / 2 + a.clock * 0.4f
            b.go(cos(q) * 13 * v, sin(q) * 13 * v)
            b.to(-sin(q) * 1.3f, cos(q) * 1.3f)
            b.to(sin(q) * 1.3f, -cos(q) * 1.3f)
            b.fill(WHITE, 0.8f)
        }
    }

    private fun torch() {
        b.box(-20f, -3f, -11f, 3f, hex(0x605C62))
        four(-11f, -2.6f, -6f, -1f, -6f, 1f, -11f, 2.6f, hex(0xD69648))
        b.light {
            val v = 0.75f + 0.35f * sin(a.clock * 37) + 0.6f * now.pulse
            b.go(-6f, -2f)
            b.to(4 * v, 0f)
            b.to(-6f, 2f)
            b.fill(hex(0x6EB4FF), 0.7f)
            b.lamp(0f, 0f, 30 * v, hex(0xFFAA50), 0.95f)
            b.lamp(0f, 0f, 9f, WHITE, 1f)
        }
    }

    private fun marker() {
        b.card(-30f, -5.6f, -13f, 5.6f, 2.4f, a.ink)
        b.box(-29f, -4f, -14f, -2f, fade(WHITE, 0.4f))
        four(-13f, -5.6f, -6f, -2.6f, -6f, 2.6f, -13f, 5.6f, hex(0xEEF0F4))
        four(-6f, -2.4f, 0f, -1f, 1f, 2f, -6f, 2.4f, a.ink)
    }

    private fun can(turn: Float) {
        val on = if (a.playing && a.told < 0.985f) 1f else 0.2f
        b.light {
            b.at(-14f, 0f) { b.fan(18f, 0.68f, a.ink, 0.55f * on) }
            b.lamp(0f, 0f, 24f, a.ink, 0.7f * on)
        }
        b.at(-22f, 0f, turn = -turn) {
            b.card(-5f, -3f, 5f, 18f, 2.4f, hex(0xD6DCE8))
            b.box(-5f, 3f, 5f, 12f, a.ink)
            b.card(-3f, -8f, 3f, -3f, 1.4f, hex(0xECF0F8))
        }
    }

    // ---- o balanço ----

    /** As cordas e, no espaço, o cabo que o prende à nave. */
    private fun ropes() {
        val space = a[Pace.Ultra]
        val day = a[Pace.Day]
        val by = 1 - space
        if (space > 0.02f) {
            val sx = 334 - a.x
            val sy = 60 - a.y
            b.go(0f, -26f)
            b.bend(30f, 20f, sx - 20, sy + 90 + sin(a.clock * 0.6f) * 14, sx, sy)
            b.wire(hex(0xBECDEB), space * 0.8f, 1.5f)
        }
        if (by < 0.02f) return
        val rope = mix(mix(hex(0xA48662), hex(0x787882), a[Pace.Slowed] + a[Pace.Super]), hex(0x68605C), day)
        for (s in SIDES) {
            for (k in 0..1) {
                b.go(s * 22, 0f)
                b.to(s * 15, -46f)
                b.to(s * 13, -400f)
                b.wire(if (k == 0) dim(rope, 0.4f) else rope, by, if (k == 0) 2.8f else 1.5f)
            }
            if (day > 0.02f) for (i in 0 until 30) {
                val y = -6f - i * 9
                b.oval(s * (if (y > -46) 22 + y * 0.152f else 15f), y, 2f, 3.6f, hex(0x5C5450), day)
            }
        }
    }

    /** A tábua, o balde e o lampião. */
    private fun plank() {
        val by = 1 - a[Pace.Ultra]
        if (by < 0.02f) return
        val day = a[Pace.Day]
        val neon = a[Pace.Night]
        val wood = mix(mix(mix(hex(0x9C683E), hex(0x5C5458), a[Pace.Slowed] * 0.7f + a[Pace.Super]), hex(0x584E4A), day), hex(0xFFD65A), a[Pace.Sped])
        b.card(-28f, -1f, 28f, 6f, 2f, dim(wood, 0.4f), by)
        b.card(-27f, 0f, 27f, 4.6f, 1.6f, wood, by)
        b.box(-26f, 0.4f, 26f, 1.5f, fade(mix(wood, WHITE, 0.35f), by * 0.7f))
        if (neon > 0.02f) b.light {
            b.line(-27f, 7f, 27f, 7f, 2f, fade(a.accent, neon * (0.7f + 0.3f * now.pulse)))
            b.lamp(0f, 12f, 40f, a.accent, neon * (0.3f + 0.4f * now.pulse), 0.4f)
        }
        if (day > 0.02f) for (i in -3..3) b.dot(i * 8f, 2.4f, 1f, hex(0xBEAA96), day)
        val jump = now.kick * a[Air.Bass] * 7
        b.at(-a.side * 19, -jump * 0.3f) {
            four(-5.6f, -10f, 5.6f, -10f, 4.6f, 0f, -4.6f, 0f, hex(0x363842), by)
            b.box(-4.8f, -9f, -3f, -1f, fade(hex(0x787E8C), by * 0.8f))
            b.oval(0f, -10f, 5.6f, 1.9f, a.ink, by)
            if (jump > 1) for (i in -2..2) b.dot(i * 3.4f * (1 + now.hitAge * 5), -12 - jump * (1.6f - abs(i) * 0.3f) + now.hitAge * 40, 1.4f, a.ink, by * now.kick)
        }
        val lamp = max(a[Pace.Slowed], a[Pace.Super])
        if (lamp > 0.02f) b.at(a.side * 17, -46f, turn = sin(a.clock * 1.3f) * 0.08f - a.swing) {
            b.line(0f, 0f, 0f, 9f, 1f, fade(hex(0x786E68), lamp))
            b.light { b.lamp(0f, 15f, 46 + 12 * now.pulse, hex(0xFFBA68), lamp * 0.5f) }
            b.card(-4f, 8f, 4f, 11f, 1f, hex(0x463A32), lamp)
            b.card(-3.2f, 11f, 3.2f, 19f, 2f, hex(0xFFE2A0), lamp)
            b.card(-4f, 18.6f, 4f, 21f, 1f, hex(0x463A32), lamp)
        }
    }

    fun draw() {
        val space = a[Pace.Ultra]
        val turn = a.swing * (1 - space) + space * sin(a.clock * 0.5f) * 0.12f
        val c = cos(-turn)
        val s = sin(-turn)
        val dx = a.tipX - a.x
        val dy = a.tipY - a.y
        val e = a.ending
        b.at(a.x, a.y + sin(a.clock * 1.1f) * 1.2f + space * sin(a.clock * 0.7f) * 4, SIZE, turn) {
            ropes()
            body(lerp((dx * c - dy * s) / SIZE, a.side * 20, e), lerp((dx * s + dy * c) / SIZE, -34f, e), a.side)
            plank()
        }
    }

    /** No salão do Super Slowed, a sombra dele cresce na parede. */
    fun giant() {
        val by = a[Pace.Super]
        shadow = true
        b.ghost(0.5f * by * (1 - now.burst)) {
            b.at(a.x - a.side * 40, a.y + 64, 2.7f + 0.2f * now.pulse, a.swing * 1.6f) { body((a.tipX - a.x) * 0.8f, (a.tipY - a.y) * 0.8f - 8, a.side) }
        }
        shadow = false
    }

    fun crumbs() {
        var bright = false
        for (p in a.bits) if (p.bright) bright = true else (p.age / p.life).let { b.dot(p.x, p.y, p.size * (1 - it * 0.5f), p.color, 1 - it * it) }
        if (bright) b.light {
            for (p in a.bits) if (p.bright) {
                val v = 1 - p.age / p.life
                b.spark(p.x, p.y, p.size * 2.4f, p.color, v * 0.8f)
                b.line(p.x, p.y, p.x - p.vx * 0.02f, p.y - p.vy * 0.02f, p.size, fade(mix(p.color, WHITE, 0.5f), v))
            }
        }
    }

    /** Na Chuva, um guarda-chuva preso na tábua. */
    fun umbrella(by: Float) = b.at(a.x, a.y, turn = a.swing) {
        val o = a.side * 13
        b.line(o, 0f, o, -88f, 1.8f, fade(hex(0x3C3846), by))
        b.go(o - 35, -71f)
        b.curve(o, -117f, o + 35, -71f)
        b.fill(dim(a.accent, 0.35f), by)
        b.go(o - 34, -72f)
        b.curve(o, -115f, o + 34, -72f)
        for (i in 0 until 4) b.curve(o + 34 - (i + 0.5f) * 17, -78f, o + 34 - (i + 1) * 17, -72f)
        b.fill(mix(a.accent, hex(0xE63C46), 0.25f), by)
        for (i in 0 until 5) {
            val q = a.clock / 0.45f + i * 0.3f
            val at = chance(i + floor(q).toInt() * 5)
            val u = q - floor(q)
            b.path()
            b.arc(o - 24 + at * 48, -90 + abs(at - 0.5f) * 26, 1 + u * 5, 1 + u * 5, PI, TAU)
            b.wire(WHITE, by * (1 - u) * 0.7f, 1f)
        }
    }

    private companion object {
        /** O boneco é um pouco maior que no primeiro desenho dele. */
        const val SIZE = 1.22f
        val SHADOW = hex(0x020206)
        val SIDES = floatArrayOf(-1f, 1f)

        /** A madeira e as juntas, por velocidade. */
        val LOOKS = arrayOf(
            intArrayOf(hex(0xD6A66C), hex(0xB07E4C)),
            intArrayOf(hex(0xB0A496), hex(0x7E7674)),
            intArrayOf(hex(0x807064), hex(0x5C504C)),
            intArrayOf(hex(0xE2E8F4), hex(0x96A4BE)),
            intArrayOf(hex(0xBE8442), hex(0x705236)),
            intArrayOf(hex(0xFFC45C), hex(0xFF6E78)),
            intArrayOf(hex(0x363254), hex(0x605696)),
        )
        val SHAFTS = intArrayOf(hex(0xC48C52), hex(0x5C6280), hex(0x5C4C42), hex(0xD2DEF5), hex(0x78767C), hex(0xFAFAFC), hex(0x5C5882))
        val PENS = intArrayOf(hex(0x50DCFF), hex(0xFFE25A), hex(0x82F096))
    }
}
