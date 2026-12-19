package com.slowcore.nativo.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.nativo.R
import com.slowcore.nativo.library.LibraryFormat
import com.slowcore.nativo.library.LibraryTrack
import com.slowcore.nativo.library.MusicLibrary
import com.slowcore.nativo.playback.PlayerConnection

/** A aba Playlists: "Todas as músicas" (N5.2a), que tocam a partir da escolhida, em ordem ou no aleatório (N5.2b). */
@Composable
fun LibraryScreen(library: MusicLibrary, player: PlayerConnection, listState: LazyListState) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        library.import(uris)
    }
    val tracks = library.tracks ?: return // lendo do disco: uma fração de segundo, sem piscar a tela vazia
    val importing = library.importing
    // a posição muda duas vezes por segundo; a lista só se redesenha quando muda a música
    val currentUri by remember(player) { derivedStateOf { player.state.currentUri } }
    var actionsFor by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize()) {
        if (importing > 0) ImportingRow(importing)
        if (tracks.isEmpty()) {
            EmptyMessage(
                icon = AppTab.Playlists.icon,
                title = AppTab.Playlists.emptyTitle,
                text = AppTab.Playlists.emptyText,
                action = "Adicionar do celular",
                enabled = importing == 0,
                onAction = { picker.launch(AUDIO_TYPES) },
            )
        } else {
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                // o cabeçalho sobe junto: com o celular deitado, sobra lugar para as músicas
                item(key = "header") { LibraryHeader(tracks, player, onAdd = { picker.launch(AUDIO_TYPES) }) }
                itemsIndexed(tracks, key = { _, it -> it.id }) { i, track ->
                    TrackRow(track, current = track.uri == currentUri, onPlay = { player.playTracks(tracks, i) }, onMore = { actionsFor = track.id })
                }
            }
        }
    }
    tracks.firstOrNull { it.id == actionsFor }?.let { track -> TrackActions(track, player, onDismiss = { actionsFor = null }) }
}

/** O que dá para fazer com uma música. Favoritar, salvar e excluir chegam na N5.2d. */
@Composable
private fun TrackActions(track: LibraryTrack, player: PlayerConnection, onDismiss: () -> Unit) {
    val context = LocalContext.current
    Sheet(track.title, onDismiss) {
        OptionRow(R.drawable.ic_add, "Adicionar à fila", "Toca depois das que já estão na fila") {
            player.addTrack(track)
            Toast.makeText(context, "Adicionada à fila.", Toast.LENGTH_SHORT).show()
            onDismiss()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibraryHeader(tracks: List<LibraryTrack>, player: PlayerConnection, onAdd: () -> Unit) {
    // em pé, os botões descem para a linha de baixo; deitado, cabe tudo numa só
    FlowRow(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.align(Alignment.CenterVertically).padding(end = 16.dp)) {
            Text(
                "Todas as músicas",
                color = StudioColors.Text,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() },
            )
            Text(LibraryFormat.summary(tracks), color = StudioColors.Muted, fontSize = 13.sp)
        }
        Row(
            if (LocalConfiguration.current.screenWidthDp < 480) Modifier.fillMaxWidth() else Modifier,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SmallButton("Adicionar", icon = R.drawable.ic_add, spoken = "Adicionar do celular", onClick = onAdd)
            Spacer(Modifier.weight(1f, fill = LocalConfiguration.current.screenWidthDp < 480))
            IconButton(
                onClick = { player.playTracks(tracks, shuffle = true) },
                colors = IconButtonDefaults.iconButtonColors(containerColor = StudioColors.Card, contentColor = StudioColors.Text),
                modifier = Modifier.size(48.dp),
            ) { Icon(painterResource(R.drawable.ic_shuffle), "Tocar no aleatório", modifier = Modifier.size(22.dp)) }
            IconButton(
                onClick = { player.playTracks(tracks) },
                colors = IconButtonDefaults.iconButtonColors(containerColor = StudioColors.Violet, contentColor = Color.White),
                modifier = Modifier.size(56.dp),
            ) { Icon(painterResource(R.drawable.ic_play), "Tocar tudo", modifier = Modifier.size(30.dp)) }
        }
    }
}

@Composable
private fun ImportingRow(count: Int) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(20.dp), color = StudioColors.VioletLight, strokeWidth = 2.dp)
        Text(LibraryFormat.importing(count), color = StudioColors.Text, fontSize = 14.sp)
    }
}

@Composable
private fun TrackRow(track: LibraryTrack, current: Boolean, onPlay: () -> Unit, onMore: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClickLabel = "tocar", role = Role.Button, onClick = onPlay)
                .semantics { if (current) stateDescription = "música atual" }
                .heightIn(min = 60.dp)
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Thumbnail(track.coverPath, 44.dp)
            Column(Modifier.weight(1f)) {
                Text(track.title, color = if (current) StudioColors.VioletLight else StudioColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.subtitle, color = StudioColors.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(onClick = onMore, modifier = Modifier.size(48.dp)) {
            Icon(painterResource(R.drawable.ic_more_horiz), "Mais ações de ${track.title}", tint = StudioColors.Muted)
        }
    }
}
