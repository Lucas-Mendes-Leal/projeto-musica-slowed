package com.slowcore.nativo.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.nativo.R
import com.slowcore.nativo.library.LibraryFormat
import com.slowcore.nativo.library.LibraryTrack
import com.slowcore.nativo.library.MusicLibrary

/** A aba Playlists (N5.2a): por enquanto, "Todas as músicas" e "Adicionar do celular". */
@Composable
fun LibraryScreen(library: MusicLibrary, listState: LazyListState) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        library.import(uris)
    }
    val tracks = library.tracks ?: return // lendo do disco: uma fração de segundo, sem piscar a tela vazia
    val importing = library.importing
    Column(Modifier.fillMaxSize()) {
        if (tracks.isNotEmpty()) LibraryHeader(tracks, onAdd = { picker.launch(AUDIO_TYPES) })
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
                items(tracks, key = { it.id }) { TrackRow(it) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibraryHeader(tracks: List<LibraryTrack>, onAdd: () -> Unit) {
    // com a letra do sistema grande, o botão desce para a linha de baixo
    FlowRow(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.align(Alignment.CenterVertically)) {
            Text(
                "Todas as músicas",
                color = StudioColors.Text,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() },
            )
            Text(LibraryFormat.summary(tracks), color = StudioColors.Muted, fontSize = 13.sp)
        }
        SmallButton("Adicionar", icon = R.drawable.ic_add, spoken = "Adicionar do celular", onClick = onAdd)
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
private fun TrackRow(track: LibraryTrack) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .padding(vertical = 6.dp)
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumbnail(track.coverPath, 44.dp)
        Column(Modifier.weight(1f)) {
            Text(track.title, color = StudioColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.subtitle, color = StudioColors.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
