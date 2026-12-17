package com.slowcore.nativo.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.nativo.R
import com.slowcore.nativo.playback.PlayerConnection
import com.slowcore.nativo.playback.PlayerFormat
import kotlinx.coroutines.delay

/** N4.1a: a aba Player com o motor nativo. Escolher músicas do celular, tocar, pular e arrastar. */
@Composable
fun PlayerScreen(connection: PlayerConnection) {
    val state = connection.state
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        connection.playUris(uris)
    }
    val pick = { picker.launch(arrayOf("audio/*")) }

    // a posição anda sozinha enquanto toca
    LaunchedEffect(state.isPlaying) {
        while (state.isPlaying) {
            connection.refresh()
            delay(250)
        }
    }

    if (!state.hasQueue) {
        EmptyPlayer(onPick = pick)
        return
    }

    var dragging by remember { mutableStateOf<Float?>(null) }
    val duration = state.durationMs.coerceAtLeast(1)
    val fraction = dragging ?: (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Text("Tocando agora · ${state.queueLabel}", color = StudioColors.Muted, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        Text(
            text = state.title.ifEmpty { "Carregando…" },
            color = StudioColors.Text,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(20.dp))
        Slider(
            value = fraction,
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { connection.seekTo((it * duration).toLong()) }
                dragging = null
            },
            colors = SliderDefaults.colors(
                thumbColor = StudioColors.VioletLight,
                activeTrackColor = StudioColors.Violet,
                inactiveTrackColor = StudioColors.Border,
            ),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(PlayerFormat.time((fraction * duration).toLong()), color = StudioColors.Muted, fontSize = 13.sp)
            Text(PlayerFormat.time(state.durationMs), color = StudioColors.Muted, fontSize = 13.sp)
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { connection.previous() }, modifier = Modifier.size(56.dp)) {
                Icon(painterResource(R.drawable.ic_skip_previous), "Anterior", tint = StudioColors.Text, modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.width(20.dp))
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .background(StudioColors.Violet, CircleShape)
                    .clickable { connection.togglePlay() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                    contentDescription = if (state.isPlaying) "Pausar" else "Tocar",
                    tint = StudioColors.Text,
                    modifier = Modifier.size(36.dp),
                )
            }
            Spacer(Modifier.width(20.dp))
            IconButton(onClick = { connection.next() }, modifier = Modifier.size(56.dp)) {
                Icon(painterResource(R.drawable.ic_skip_next), "Próxima", tint = StudioColors.Text, modifier = Modifier.size(32.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        OutlinedButton(
            onClick = pick,
            border = BorderStroke(1.dp, StudioColors.Border),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(painterResource(R.drawable.ic_add), contentDescription = null, tint = StudioColors.VioletLight)
            Spacer(Modifier.width(8.dp))
            Text("Escolher outras músicas", color = StudioColors.Text)
        }
        Spacer(Modifier.height(12.dp))
        Text("Fila", color = StudioColors.Muted, fontSize = 13.sp)
        Spacer(Modifier.height(4.dp))
        LazyColumn(Modifier.fillMaxWidth()) {
            itemsIndexed(state.queueTitles) { i, title ->
                val current = i == state.index
                Text(
                    text = title,
                    color = if (current) StudioColors.VioletLight else StudioColors.Text,
                    fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { connection.jumpTo(i) }
                        .padding(vertical = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun EmptyPlayer(onPick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .background(StudioColors.Violet.copy(alpha = 0.18f), RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_tab_player), null, tint = StudioColors.VioletLight, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(AppTab.Player.emptyTitle, color = StudioColors.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(AppTab.Player.emptyText, color = StudioColors.Muted, fontSize = 15.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onPick,
            colors = ButtonDefaults.buttonColors(containerColor = StudioColors.Violet, contentColor = StudioColors.Text),
            modifier = Modifier.height(48.dp),
        ) {
            Icon(painterResource(R.drawable.ic_add), contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Escolher músicas", fontSize = 16.sp)
        }
    }
}
