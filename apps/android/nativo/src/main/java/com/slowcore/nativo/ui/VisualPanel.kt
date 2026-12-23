package com.slowcore.nativo.ui

import android.animation.ValueAnimator
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.slowcore.nativo.R
import com.slowcore.nativo.playback.PlayerUiState
import com.slowcore.nativo.ui.backdrop.PlayerBackground
import com.slowcore.nativo.ui.backdrop.PlayerVisual
import com.slowcore.nativo.ui.backdrop.performer.PerformerStyle
import com.slowcore.nativo.ui.backdrop.performer.Rehearsals
import com.slowcore.nativo.ui.backdrop.rememberBackdropPreviews

/**
 * N7.2c: a escolha do visual do Player num painel do lado direito, com uma miniatura de cada fundo. Antes era uma fileira
 * numa janela baixa, que escondia quase todos. O Player continua à vista do lado, já com o fundo tocado. Fecha no X, no
 * voltar, tocando fora ou arrastando para a direita. Um fundo novo em [PlayerBackground] aparece aqui sozinho.
 */
@Composable
internal fun VisualPanel(state: PlayerUiState, onDismiss: () -> Unit) {
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    val close = { shown.targetState = false }
    LaunchedEffect(shown.currentState, shown.isIdle) { if (shown.isIdle && !shown.currentState && !shown.targetState) onDismiss() }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        DarkSystemBars()
        val view = LocalView.current
        SideEffect { (view.parent as? DialogWindowProvider)?.window?.setDimAmount(0f) } // para ver o fundo de verdade
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val width = (maxWidth * 0.64f).coerceIn(232.dp, 400.dp)
            Spacer(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) { detectHorizontalDragGestures { _, _ -> } }
                    .clickable(interactionSource = null, indication = null, onClick = close)
                    .clearAndSetSemantics {},
            )
            AnimatedVisibility(shown, Modifier.align(Alignment.CenterEnd), enter = slideInHorizontally { it }, exit = slideOutHorizontally { it }) {
                var dragged by remember { mutableFloatStateOf(0f) }
                val shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
                Column(
                    Modifier
                        .width(width)
                        .fillMaxHeight()
                        .clip(shape)
                        .background(StudioColors.Card)
                        .border(1.dp, StudioColors.Border, shape)
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures(onDragStart = { dragged = 0f }) { _, by ->
                                dragged += by
                                if (dragged > 56.dp.toPx()) close()
                            }
                        }
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End)),
                ) { PanelContent(state, close) }
            }
        }
    }
}

@Composable
private fun PanelContent(state: PlayerUiState, onClose: () -> Unit) {
    val visual = PlayerVisual.get(LocalContext.current)
    val previews = rememberBackdropPreviews(state.coverUri, state.wave, state.currentUri, state.durationMs)
    Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Visual", color = StudioColors.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).semantics { heading() })
        IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_close), "Fechar", tint = StudioColors.Text) }
    }
    LazyVerticalGrid(
        GridCells.Adaptive(96.dp),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(PlayerBackground.entries) { BackdropTile(it, previews[it], chosen = visual.background == it) { visual.choose(it) } }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Hint(visual.background.text)
                if (visual.background == PlayerBackground.Performer && state.currentUri != null) PerformerStyles(state.currentUri)
                SwitchRow("Morador", "Um bichinho que empurra a música e reage a você", visual.pet) { visual.usePet(it) }
                SwitchRow("Vinil girando", null, visual.vinyl) { visual.useVinyl(it) }
                SwitchRow("Fita VHS por cima", null, visual.vhs) { visual.useVhs(it) }
                if (visual.isOn && !ValueAnimator.areAnimatorsEnabled()) Hint("As animações do Android estão desligadas, então o visual fica parado.")
                if (visual.isOn) SmallButton("Desligar tudo") { visual.turnOff() }
            }
        }
    }
}

/** N7.5: o jeito do Intérprete nesta música. O Automático diz qual ele escolheu. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PerformerStyles(uri: String) {
    val rehearsals = Rehearsals.get(LocalContext.current)
    val chosen = rehearsals.styleOf(uri)
    val found = rehearsals.show?.takeIf { it.uri == uri && chosen == null }?.style
    Text("Jeito nesta música", color = StudioColors.Text, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AmbienceChip(if (found == null) "Automático" else "Automático: ${found.label}", on = chosen == null, disabled = false) { rehearsals.choose(uri, null) }
        for (style in PerformerStyle.entries) AmbienceChip(style.label, on = chosen == style, disabled = false) { rehearsals.choose(uri, style) }
    }
}

@Composable
private fun BackdropTile(background: PlayerBackground, preview: ImageBitmap?, chosen: Boolean, onClick: () -> Unit) = Column(
    Modifier
        .clip(RoundedCornerShape(14.dp))
        .selectable(chosen, role = Role.RadioButton, onClick = onClick),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1.5f)
            .clip(shape)
            .background(if (background == PlayerBackground.Auto) AutoColors else ClassicColors)
            .border(if (chosen) 2.dp else 1.dp, if (chosen) StudioColors.VioletLight else StudioColors.Border, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (preview != null) Image(preview, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (background == PlayerBackground.Auto) Icon(painterResource(R.drawable.ic_tab_studio), contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
        if (chosen) {
            Icon(
                painterResource(R.drawable.ic_check), contentDescription = null, tint = Color.White,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(20.dp)
                    .background(StudioColors.Violet, CircleShape)
                    .padding(3.dp),
            )
        }
    }
    Text(
        background.label, color = if (chosen) StudioColors.Text else StudioColors.Muted, fontSize = 13.sp, lineHeight = 16.sp,
        fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal, textAlign = TextAlign.Center, maxLines = 2, letterSpacing = 0.sp,
        style = LocalTextStyle.current.copy(hyphens = Hyphens.Auto), // com a letra do sistema grande
        modifier = Modifier.padding(vertical = 5.dp),
    )
}

private val ClassicColors = Brush.verticalGradient(listOf(Color(0xFF2B2150), StudioColors.Bg))
private val AutoColors = Brush.linearGradient(listOf(StudioColors.Violet, StudioColors.Cyan))
