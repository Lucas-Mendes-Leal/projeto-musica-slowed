package com.slowcore.nativo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.nativo.R
import com.slowcore.nativo.discover.Discover
import com.slowcore.nativo.discover.ListenAgain
import com.slowcore.nativo.library.LibraryTrack
import com.slowcore.nativo.library.MusicLibrary
import com.slowcore.nativo.playback.PlayerConnection

private enum class DiscoverPart(val label: String) { ListenAgain("Ouvir de novo"), Releases("Lançamentos"), Radios("Rádios"), Recap("Retrospectiva"), Backup("Backup") }

/**
 * A parte Descobrir da aba Playlists, como em `DiscoverSection.tsx`: as músicas paradas há mais tempo (N5.5a) e a
 * retrospectiva do mês (N5.5b).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DiscoverScreen(tracks: List<LibraryTrack>, favorites: Set<String>, library: MusicLibrary, player: PlayerConnection, header: @Composable () -> Unit) {
    val context = LocalContext.current
    val discover = remember { Discover.get(context) }
    LaunchedEffect(tracks) { discover.refresh(tracks) }
    val shown = discover.listenAgain
    val currentUri by remember(player) { derivedStateOf { player.state.currentUri } }
    var actionsFor by rememberSaveable { mutableStateOf<String?>(null) }
    var clearing by rememberSaveable { mutableStateOf(false) }
    var part by rememberSaveable { mutableStateOf(DiscoverPart.ListenAgain) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    val releases = discover.releases
    val radios = discover.radios

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
    ) {
        item(key = "header") { header() }
        item(key = "parts") {
            FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DiscoverPart.entries.forEach {
                    val count = when (it) {
                        DiscoverPart.ListenAgain -> shown?.items?.size ?: 0
                        DiscoverPart.Releases -> releases?.items?.size ?: 0
                        DiscoverPart.Radios -> radios.radios.size
                        else -> 0
                    }
                    SmallButton(if (count > 0) "${it.label} ($count)" else it.label, on = it == part) { part = it }
                }
            }
        }
        when (part) {
            DiscoverPart.Recap -> item(key = "recap") { RecapSection(discover.recapSource) }
            DiscoverPart.Backup -> item(key = "backup") { BackupSection() }
            DiscoverPart.Releases -> releasesPart(discover, releases)
            DiscoverPart.Radios -> radiosPart(radios) { removing = it.id }
            DiscoverPart.ListenAgain -> Unit
        }
        if (part != DiscoverPart.ListenAgain) return@LazyColumn
        if (shown == null) return@LazyColumn // lendo do disco: uma fração de segundo
        item(key = "title") { ListenAgainTitle(shown, onClear = { clearing = true }) }
        items(shown.items, key = { it.track.id }) { item ->
            TrackRow(
                item.track,
                current = item.track.uri == currentUri,
                favorite = item.track.id in favorites,
                subtitle = item.subtitle,
                onPlay = { player.playTracks(shown.items.map { it.track }, shown.items.indexOf(item)) },
                onMore = { actionsFor = item.track.id },
            )
        }
    }
    tracks.firstOrNull { it.id == actionsFor }?.let { track ->
        TrackActions(track, track.id in favorites, playlistId = null, library, player, onDismiss = { actionsFor = null })
    }
    radios.radios.firstOrNull { it.id == removing }?.let { radio ->
        Sheet("Remover a rádio?", onDismiss = { removing = null }) {
            Text("“${radio.name}” sai da lista de rádios guardadas. As músicas baixadas ficam. Não dá para desfazer.", color = StudioColors.Text, fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("Remover", on = true, color = Danger, icon = R.drawable.ic_delete) {
                    discover.removeRadio(radio.id)
                    removing = null
                }
                SmallButton("Cancelar") { removing = null }
            }
        }
    }
    if (clearing) ClearHistorySheet(onClear = { discover.clearHistory(); clearing = false }, onDismiss = { clearing = false })
}

@Composable
private fun ListenAgainTitle(shown: ListenAgain, onClear: () -> Unit) = Column(
    Modifier.padding(top = 8.dp, bottom = 4.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    Hint(
        if (shown.items.isEmpty()) "Nenhuma música parada por enquanto. Aqui aparecem as que você não ouve há 14 dias ou mais."
        else "Paradas há 14 dias ou mais, ou que você ainda não ouviu.",
    )
    if (shown.hasHistory) SmallButton("Limpar histórico", icon = R.drawable.ic_delete, onClick = onClear)
}

@Composable
private fun ClearHistorySheet(onClear: () -> Unit, onDismiss: () -> Unit) = Sheet("Limpar o histórico?", onDismiss) {
    Text(
        "O app esquece quantas vezes e quando você ouviu cada música, e a retrospectiva recomeça do zero. As músicas e as playlists ficam. Não dá para desfazer.",
        color = StudioColors.Text,
        fontSize = 14.sp,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SmallButton("Limpar", on = true, color = Danger, icon = R.drawable.ic_delete, onClick = onClear)
        SmallButton("Cancelar", onClick = onDismiss)
    }
}
