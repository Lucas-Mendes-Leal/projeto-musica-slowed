package com.slowcore.nativo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.slowcore.nativo.R
import com.slowcore.nativo.playback.PlayerConnection
import kotlinx.coroutines.delay

/**
 * N5.2b: o que está tocando, embaixo da aba Playlists, como em `PlaylistMiniPlayer.tsx`. O aleatório fica à
 * vista (no app antigo ele se escondia atrás de "…"). Tocar no nome abre o Player.
 */
@Composable
fun MiniPlayer(connection: PlayerConnection, onOpen: () -> Unit) {
    val state = connection.state
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, state.isPlaying) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (state.isPlaying) {
                connection.refreshPosition()
                delay(500)
            }
        }
    }
    if (!state.hasQueue) return

    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .clip(shape)
            .background(StudioColors.Card)
            .border(1.dp, StudioColors.Violet.copy(alpha = 0.4f), shape),
    ) {
        Row(Modifier.padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .clickable(onClickLabel = "abrir o Player", role = Role.Button, onClick = onOpen)
                    .heightIn(min = 56.dp)
                    .padding(start = 10.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Thumbnail(state.coverUri?.toUri()?.path, 40.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        state.title.ifEmpty { "Carregando…" },
                        color = StudioColors.Text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(state.effectLabel, color = StudioColors.VioletLight, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (state.canShuffle) {
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .toggleable(state.shuffled, role = Role.Switch) { connection.setShuffle(it) }
                        .semantics { contentDescription = "Aleatório" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_shuffle),
                        contentDescription = null,
                        tint = if (state.shuffled) StudioColors.VioletLight else StudioColors.Muted,
                        modifier = Modifier.size(22.dp),
                    )
                    if (state.shuffled) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 6.dp)
                                .size(4.dp)
                                .background(StudioColors.VioletLight, CircleShape),
                        )
                    }
                }
            }
            IconButton(
                onClick = { connection.togglePlay() },
                colors = IconButtonDefaults.iconButtonColors(containerColor = StudioColors.Violet, contentColor = Color.White),
                modifier = Modifier.size(48.dp).padding(2.dp),
            ) {
                Icon(painterResource(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play), if (state.isPlaying) "Pausar" else "Tocar")
            }
            IconButton(
                onClick = { connection.next() },
                enabled = state.hasNext,
                colors = IconButtonDefaults.iconButtonColors(contentColor = StudioColors.Text, disabledContentColor = StudioColors.Text.copy(alpha = 0.3f)),
                modifier = Modifier.size(48.dp),
            ) { Icon(painterResource(R.drawable.ic_skip_next), "Próxima") }
        }
        val progress = if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
        Box(
            Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(StudioColors.Border)
                .drawBehind { drawRect(StudioColors.Violet, size = Size(size.width * progress, size.height)) },
        )
    }
}
