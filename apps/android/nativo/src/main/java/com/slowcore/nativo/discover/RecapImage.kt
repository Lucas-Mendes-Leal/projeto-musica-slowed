package com.slowcore.nativo.discover

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import com.slowcore.studio.playlist.MonthlyRecap
import com.slowcore.studio.playlist.RecapItem

/** N5.5b: a imagem da retrospectiva para guardar ou mandar, desenhada como a do app antigo (1080 × 1350). */
object RecapImage {
    const val WIDTH = 1080
    const val HEIGHT = 1350
    private const val PAD = 64f

    fun fileName(recap: MonthlyRecap) = "slowcore-retrospectiva-${recap.month}.png"

    /** Fora da linha da tela: leva uns 50 ms. */
    fun draw(recap: MonthlyRecap): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        val w = WIDTH.toFloat()
        val h = HEIGHT.toFloat()
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        fill.shader = LinearGradient(0f, 0f, w, h, intArrayOf(0xFF0E1016.toInt(), 0xFF131624.toInt(), 0xFF0B0D14.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, fill)
        glow(c, w * 0.85f, 110f, 420f, 0x478B5CF6)
        glow(c, w * 0.15f, h - 140f, 380f, 0x3306B6D4)

        text(c, "SLOWCORE STUDIO · RETROSPECTIVA", PAD, 96f, 24f, 700, 0xFFA78BFA)
        text(c, recap.label, PAD, 162f, 54f, 800, 0xFFF9FAFB, w - PAD * 2)
        recap.since?.let { text(c, "Contando neste aparelho desde $it", PAD, 204f, 22f, 500, 0xFF9CA3AF) }

        val gap = 24f
        val cardW = (w - PAD * 2 - gap) / 2
        val cardH = 156f
        val top = 246f
        Stats.of(recap).forEachIndexed { i, stat ->
            val x = PAD + i % 2 * (cardW + gap)
            val y = top + i / 2 * (cardH + gap)
            box(c, x, y, cardW, cardH)
            text(c, stat.label.uppercase(), x + 28, y + 42, 18f, 700, 0xFF9CA3AF)
            text(c, stat.value, x + 28, y + 92, 34f, 800, stat.color, cardW - 56)
            text(c, stat.detail, x + 28, y + 128, 20f, 500, 0xFFD1D5DB, cardW - 56)
        }
        val lists = top + cardH * 2 + gap + 42
        list(c, lists, "MÚSICAS MAIS OUVIDAS", recap.topTracks, "Nenhuma música neste mês.")
        list(c, lists + 286 + 24, "ARTISTAS MAIS OUVIDOS", recap.topArtists, "Nenhum artista neste mês.")
        text(c, "SlowCore Studio · 100% no seu aparelho · Nada é enviado", PAD, h - 46, 20f, 600, 0xFF6B7280)
        return bitmap
    }

    private fun list(c: Canvas, y: Float, title: String, items: List<RecapItem>, empty: String) {
        val w = WIDTH - PAD * 2
        box(c, PAD, y, w, 286f)
        text(c, title, PAD + 32, y + 46, 20f, 700, 0xFFA78BFA)
        if (items.isEmpty()) text(c, empty, PAD + 32, y + 120, 24f, 500, 0xFF9CA3AF)
        items.take(3).forEachIndexed { i, item ->
            val row = y + 98 + i * 66
            text(c, "${i + 1}.", PAD + 32, row, 26f, 800, 0xFF8B5CF6)
            text(c, item.name, PAD + 78, row, 26f, 700, 0xFFF3F4F6, w - 280)
            val time = MonthlyRecap.duration(item.seconds)
            val paint = paint(22f, 600, 0xFF67E8F9)
            c.drawText(time, PAD + w - 32 - paint.measureText(time), row, paint)
        }
    }

    private fun box(c: Canvas, x: Float, y: Float, w: Float, h: Float) {
        val rect = RectF(x, y, x + w, y + h)
        c.drawRoundRect(rect, 24f, 24f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF161A24.toInt() })
        c.drawRoundRect(rect, 24f, 24f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; color = 0xFF262B3A.toInt() })
    }

    private fun glow(c: Canvas, x: Float, y: Float, radius: Float, color: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = RadialGradient(x, y, radius, color, color and 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), paint)
    }

    private fun text(c: Canvas, text: String, x: Float, y: Float, size: Float, weight: Int, color: Long, maxWidth: Float? = null) {
        val paint = paint(size, weight, color)
        val shown = if (maxWidth == null) text else TextUtils.ellipsize(text, paint, maxWidth, TextUtils.TruncateAt.END).toString()
        c.drawText(shown, x, y, paint)
    }

    private fun paint(size: Float, weight: Int, color: Long) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color.toInt()
        typeface = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Typeface.create(Typeface.SANS_SERIF, weight, false)
        } else {
            Typeface.create(Typeface.SANS_SERIF, if (weight >= 700) Typeface.BOLD else Typeface.NORMAL)
        }
    }
}

/** Os quatro números do alto, iguais na tela e na imagem. */
data class Stats(val label: String, val value: String, val detail: String, val color: Long) {
    companion object {
        fun of(r: MonthlyRecap): List<Stats> = listOf(
            Stats("Tempo ouvido", MonthlyRecap.duration(r.seconds), count(r.days, "dia", "dias") + " com música", 0xFFC4B5FD),
            Stats(
                "Músicas e artistas",
                count(r.tracks, "música", "músicas"),
                count(r.artists, "artista", "artistas") + " · ouvidas " + count(r.plays, "vez", "vezes"),
                0xFF67E8F9,
            ),
            Stats(
                "Efeito favorito",
                r.effect?.label ?: "Nenhum ainda",
                r.effect?.let { "${it.percent}% do tempo (${MonthlyRecap.duration(it.seconds)})" } ?: "Toque músicas com efeito",
                0xFFF9A8D4,
            ),
            Stats("Dia em que mais ouviu", r.peakDay?.name ?: "—", r.peakDay?.let { MonthlyRecap.duration(it.seconds) } ?: "Sem registros ainda", 0xFFA7F3D0),
        )

        private fun count(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"
    }
}
