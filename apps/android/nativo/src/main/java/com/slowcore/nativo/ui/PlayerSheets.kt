package com.slowcore.nativo.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.nativo.R
import com.slowcore.nativo.export.Exports
import com.slowcore.nativo.playback.PlayerConnection
import com.slowcore.nativo.playback.PlayerUiState
import com.slowcore.studio.SleepTimerMode

/** A fila, numa janela que sobe de baixo (N5.1a; o acabamento é da N5.1d). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QueueSheet(
    state: PlayerUiState,
    connection: PlayerConnection,
    onAdd: () -> Unit,
    onReplace: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = StudioColors.Card) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            Text("Fila · ${state.queueLabel}", color = StudioColors.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onAdd, border = BorderStroke(1.dp, StudioColors.Border), modifier = Modifier.weight(1f)) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null, tint = StudioColors.VioletLight)
                    Spacer(Modifier.width(6.dp))
                    Text("Adicionar", color = StudioColors.Text, maxLines = 1)
                }
                OutlinedButton(onClick = onReplace, border = BorderStroke(1.dp, StudioColors.Border), modifier = Modifier.weight(1f)) {
                    Text("Trocar a fila", color = StudioColors.Text, maxLines = 1)
                }
            }
            Spacer(Modifier.height(8.dp))
            // abre já na música que está tocando
            LazyColumn(Modifier.fillMaxWidth(), state = rememberLazyListState(initialFirstVisibleItemIndex = state.index)) {
                itemsIndexed(state.queueTitles) { i, title ->
                    QueueRow(
                        title = title,
                        current = i == state.index,
                        canMoveUp = i > 0,
                        canMoveDown = i < state.queueTitles.lastIndex,
                        onPlay = { connection.jumpTo(i) },
                        onMoveUp = { connection.move(i, i - 1) },
                        onMoveDown = { connection.move(i, i + 1) },
                        onRemove = { connection.removeAt(i) },
                    )
                }
            }
        }
    }
}

/** As outras funções do tocador, com o estado de cada uma no próprio botão. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun MoreSheet(state: PlayerUiState, connection: PlayerConnection, now: Long, onOpen: (PlayerDialog) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = StudioColors.Card) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
        ) {
            Text("Mais opções", color = StudioColors.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChipButton(R.drawable.ic_bedtime, state.sleepLabel(now), on = state.sleepMode != SleepTimerMode.OFF) { onOpen(PlayerDialog.Sleep) }
                ChipButton(R.drawable.ic_section, state.sectionLabel, on = state.loop.sectionActive) { onOpen(PlayerDialog.Section) }
                // N4.7b: deixa todas as músicas no mesmo volume, sem estourar (como no app antigo)
                ChipButton(R.drawable.ic_volume, state.sameVolumeLabel, on = state.sameVolume) { connection.setSameVolume(!state.sameVolume) }
                // N4.7c3: mistura o fim de uma música com o começo da próxima
                ChipButton(R.drawable.ic_crossfade, state.crossfade.label, on = state.crossfade.enabled) { onOpen(PlayerDialog.Crossfade) }
                // N4.10c: a música com o efeito num arquivo
                ChipButton(R.drawable.ic_export, exportLabel(Exports.status), on = Exports.running) { onOpen(PlayerDialog.Export) }
            }
        }
    }
}

@Composable
private fun ChipButton(icon: Int, label: String, on: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        border = BorderStroke(1.dp, if (on) StudioColors.Violet else StudioColors.Border),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (on) StudioColors.Violet.copy(alpha = 0.18f) else Color.Transparent,
        ),
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = if (on) StudioColors.VioletLight else StudioColors.Muted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = StudioColors.Text, fontSize = 14.sp, maxLines = 1)
    }
}

@Composable
private fun QueueRow(
    title: String,
    current: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onPlay: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            color = if (current) StudioColors.VioletLight else StudioColors.Text,
            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onPlay)
                .padding(vertical = 12.dp),
        )
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "Opções de $title", tint = StudioColors.Muted)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Tocar agora") }, onClick = { menu = false; onPlay() })
                if (canMoveUp) DropdownMenuItem(text = { Text("Subir na fila") }, onClick = { menu = false; onMoveUp() })
                if (canMoveDown) DropdownMenuItem(text = { Text("Descer na fila") }, onClick = { menu = false; onMoveDown() })
                DropdownMenuItem(text = { Text("Tirar da fila") }, onClick = { menu = false; onRemove() })
            }
        }
    }
}
