package com.slowcore.nativo.ui.backdrop

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.net.toUri
import com.slowcore.nativo.playback.TrackDetails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** N7.2a: a capa preparada uma vez para os fundos: as cores, ela quadrada e nítida, e ela desfocada e escurecida. */
internal class CoverArt(val palette: CoverPalette, val sharp: Bitmap, val blurred: ImageBitmap) {
    companion object {
        private const val SHARP_SIDE = 384

        /** As últimas já preparadas, para voltar ao Player sem esperar. */
        val ready = LruCache<String, CoverArt>(4)

        fun of(path: String?): CoverArt {
            val square = path?.let(::readSquare)
            val sharp = square ?: withoutCover()
            val palette = if (square == null) CoverPalette.DEFAULT else CoverPalette.of(pixels(sharp, CoverPalette.SAMPLE_SIDE)) ?: CoverPalette.DEFAULT
            val soft = CoverBlur.soften(pixels(sharp, CoverBlur.SIDE))
            val blurred = Bitmap.createBitmap(soft, CoverBlur.SIDE, CoverBlur.SIDE, Bitmap.Config.ARGB_8888)
            return CoverArt(palette, sharp, blurred.asImageBitmap())
        }

        private fun readSquare(path: String): Bitmap? = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            val sample = TrackDetails.sampleSize(bounds.outWidth, bounds.outHeight, SHARP_SIDE) ?: return null
            val image = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            // o meio da capa, como na tela
            val side = minOf(image.width, image.height)
            val left = (image.width - side) / 2
            val top = (image.height - side) / 2
            createBitmap(SHARP_SIDE, SHARP_SIDE).also {
                Canvas(it).drawBitmap(image, Rect(left, top, left + side, top + side), Rect(0, 0, SHARP_SIDE, SHARP_SIDE), Paint(Paint.FILTER_BITMAP_FLAG))
            }
        }.getOrNull()

        /** Sem capa, o mesmo degradê que aparece no lugar dela. */
        private fun withoutCover(): Bitmap = createBitmap(SHARP_SIDE, SHARP_SIDE).also {
            val side = SHARP_SIDE.toFloat()
            val colors = intArrayOf(0xFF4C1D95.toInt(), 0xFF8B5CF6.toInt(), 0xFF0891B2.toInt())
            Canvas(it).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, side, side, colors, null, Shader.TileMode.CLAMP) })
        }

        internal fun pixels(image: Bitmap, side: Int): IntArray =
            IntArray(side * side).also { image.scale(side, side).getPixels(it, 0, side, 0, 0, side, side) }
    }
}

/** O desfoque é feito uma vez numa cópia pequena, que a tela estica: desfocar a cada quadro pesou muito na 17.2. */
internal object CoverBlur {
    const val SIDE = 80
    private const val RADIUS = 5
    private const val PASSES = 3
    private const val DIM = 0.62f

    /** O texto do Player é claro: nenhuma parte da capa desfocada passa desta claridade (de 0 a 255). */
    const val MAX_LUMA = 78f

    /** Vermelho e azul puros têm pouca claridade na conta, mas gritam na tela inteira. */
    private const val MAX_CHANNEL = 125f

    fun soften(pixels: IntArray, side: Int = SIDE): IntArray {
        val channels = Array(3) { c -> FloatArray(pixels.size) { (pixels[it] shr (16 - 8 * c) and 0xFF).toFloat() } }
        for (channel in channels) repeat(PASSES) {
            blurLines(channel, side, along = 1, across = side)
            blurLines(channel, side, along = side, across = 1)
        }
        return IntArray(pixels.size) { i ->
            val r = channels[0][i]
            val g = channels[1][i]
            val b = channels[2][i]
            val luma = 0.299f * r + 0.587f * g + 0.114f * b
            val strongest = maxOf(r, g, b, 1f)
            val scale = minOf(DIM, MAX_LUMA / luma.coerceAtLeast(1f), MAX_CHANNEL / strongest)
            // um pouco mais de cor, que o desfoque tira
            fun channel(v: Float) = ((luma + (v - luma) * 1.15f) * scale).toInt().coerceIn(0, 255)
            (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
        }
    }

    private fun blurLines(values: FloatArray, side: Int, along: Int, across: Int) {
        val line = FloatArray(side)
        for (n in 0 until side) {
            val start = n * across
            for (i in 0 until side) line[i] = values[start + i * along]
            for (i in 0 until side) {
                var sum = 0f
                for (k in -RADIUS..RADIUS) sum += line[(i + k).coerceIn(0, side - 1)]
                values[start + i * along] = sum / (2 * RADIUS + 1)
            }
        }
    }
}

/** A capa atual preparada; na troca de música, a de antes fica até a nova sair. null = lendo a primeira. */
@Composable
internal fun rememberCoverArt(coverUri: String?, needed: Boolean): CoverArt? {
    val path = coverUri?.toUri()?.path
    val key = path.orEmpty()
    var art by remember { mutableStateOf(CoverArt.ready[key]) }
    LaunchedEffect(key, needed) {
        if (needed) art = CoverArt.ready[key] ?: withContext(Dispatchers.IO) { CoverArt.of(path) }.also { CoverArt.ready.put(key, it) }
    }
    return art.takeIf { needed }
}
