package com.slowcore.nativo.ui.backdrop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.slowcore.nativo.ui.StudioColors

/** 6 · Vinil girando (N7.2b): soma os graus aos poucos, para o disco não dar um salto quando o efeito muda. */
internal class Vinyl {
    var angle by mutableFloatStateOf(0f)
        private set

    fun step(seconds: Float, rate: Float) {
        angle = (angle + seconds * rate * DEGREES_PER_SECOND) % 360f
    }

    companion object {
        /** Uma volta em 3,6 s na velocidade normal, mais calmo que um disco de verdade. */
        const val DEGREES_PER_SECOND = 100f
    }
}

/** O disco no lugar da capa; [label] é a capa, que vira o selo. O brilho fica parado, como a luz da sala. */
@Composable
internal fun VinylCover(vinyl: Vinyl, side: Dp, scene: PlayerScene, modifier: Modifier = Modifier, label: @Composable () -> Unit) {
    Box(
        modifier
            .size(side)
            .sceneCover(scene)
            .drawBehind {
                val reach = size.width * 0.58f
                drawCircle(Brush.radialGradient(0.8f to Color.Black.copy(alpha = 0.55f), 1f to Color.Transparent, center = center, radius = reach), reach)
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { rotationZ = vinyl.angle }
                .drawWithCache {
                    val groove = 3.dp.toPx()
                    val grooves = Brush.radialGradient(0f to Color(0xFF0D0D10), 0.5f to Color(0xFF0D0D10), 0.75f to Color(0xFF24242A), 1f to Color(0xFF0D0D10), radius = groove, tileMode = TileMode.Repeated)
                    val edge = Stroke(1.dp.toPx())
                    onDrawBehind {
                        drawCircle(grooves)
                        // os espaços lisos entre as faixas do disco
                        for (at in TRACK_GAPS) drawCircle(Color(0xFF08080A), radius = size.width / 2 * at, style = Stroke(groove))
                        drawCircle(Color.White.copy(alpha = 0.14f), radius = (size.width - edge.width) / 2, style = edge)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(side * LABEL).clip(CircleShape), contentAlignment = Alignment.Center) { label() }
            Spacer(Modifier.size(side * 0.05f).background(StudioColors.Bg, CircleShape))
        }
        Spacer(
            Modifier
                .fillMaxSize()
                .drawWithCache {
                    val clear = Color.White.copy(alpha = 0f)
                    val shine = Brush.sweepGradient(
                        0.06f to clear, 0.12f to Color.White.copy(alpha = 0.10f), 0.18f to clear,
                        0.54f to clear, 0.61f to Color.White.copy(alpha = 0.17f), 0.68f to clear,
                    )
                    onDrawBehind { drawCircle(shine) }
                },
        )
        SceneOnCover(scene, Modifier.matchParentSize().clip(CircleShape))
    }
}

/** O tamanho do selo: maior que o de um disco de verdade, para a capa ainda dar para ver. */
private const val LABEL = 0.5f
private val TRACK_GAPS = listOf(0.62f, 0.75f, 0.87f)
