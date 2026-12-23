package com.slowcore.nativo.ui.backdrop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** N7.2c: um momento parado de cada fundo, com a capa da música, para o painel de escolha. */
internal object BackdropPreview {
    const val WIDTH = 220
    const val HEIGHT = 170

    /** A miniatura mostra um pedaço de tela com uns 230 dp de largura: gotas e pontos ficam do tamanho certo. */
    private const val DENSITY = WIDTH / 230f

    /** Chuva, fumaça e estrelas começam vazias ou espalhadas demais; alguns segundos arrumam. */
    private const val WARM_STEPS = 90

    fun draw(background: PlayerBackground, art: CoverArt, story: SongStory): ImageBitmap? {
        val backdrop = Backdrop.of(background, art, Tilt(), story, SceneLive()) ?: return null
        (backdrop as? StoryBackdrop)?.still = true
        val image = ImageBitmap(WIDTH, HEIGHT)
        val scope = CanvasDrawScope()
        fun paint() = scope.draw(Density(DENSITY), LayoutDirection.Ltr, Canvas(image), Size(WIDTH.toFloat(), HEIGHT.toFloat())) { with(backdrop) { draw(2f) } }
        paint() // o tamanho só é conhecido ao desenhar
        repeat(WARM_STEPS) { backdrop.step(1f / BackdropPace.FPS, 1f) }
        paint()
        return image
    }
}

/** As miniaturas aparecem uma a uma; na troca de música, as de antes ficam até as novas saírem. */
@Composable
internal fun rememberBackdropPreviews(coverUri: String?, wave: String?, uri: String?, durationMs: Long): Map<PlayerBackground, ImageBitmap> {
    val art = rememberCoverArt(coverUri, needed = true)
    val previews = remember { mutableStateMapOf<PlayerBackground, ImageBitmap>() }
    LaunchedEffect(art) {
        if (art == null) return@LaunchedEffect
        val story = withContext(Dispatchers.Default) { SongStory.of(wave, uri, durationMs) }
        for (background in PlayerBackground.entries) {
            withContext(Dispatchers.Default) { BackdropPreview.draw(background, art, story) }?.let { previews[background] = it }
        }
    }
    return previews
}
