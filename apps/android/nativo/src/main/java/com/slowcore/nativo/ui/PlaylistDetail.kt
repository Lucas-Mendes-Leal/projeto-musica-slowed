package com.slowcore.nativo.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.nativo.R
import com.slowcore.nativo.library.LibraryFormat
import com.slowcore.nativo.library.LibraryTrack
import com.slowcore.nativo.library.MusicLibrary
import com.slowcore.nativo.playback.PlayerConnection

/** As músicas de uma playlist ou de "Todas as músicas": tocam a partir da escolhida, em ordem ou no aleatório. */
@Composable
internal fun PlaylistDetail(
    collection: Collection,
    library: MusicLibrary,
    player: PlayerConnection,
    onBack: () -> Unit,
    onPick: () -> Unit,
    onEdit: () -> Unit,
) {
    val tracks = collection.tracks
    val playlist = collection.playlist
    // a posição muda duas vezes por segundo; a lista só se redesenha quando muda a música
    val currentUri by remember(player) { derivedStateOf { player.state.currentUri } }
    var actionsFor by rememberSaveable { mutableStateOf<String?>(null) }
    var menu by rememberSaveable { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var wantsOrganize by rememberSaveable { mutableStateOf(false) }
    val organizing = wantsOrganize && playlist != null && tracks.size > 1

    Column(Modifier.fillMaxSize()) {
        if (organizing) {
            // fica parada em cima: a lista rola e o "Concluir" continua à mão
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Organizando ${collection.name}", color = StudioColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                SmallButton("Concluir", on = true) { wantsOrganize = false }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState(), contentPadding = PaddingValues(bottom = 16.dp)) {
            // o cabeçalho sobe junto: com o celular deitado, sobra lugar para as músicas
            item(key = "header") {
                DetailHeader(
                    collection,
                    onBack = onBack,
                    onMenu = { menu = true },
                    onShuffle = { player.playTracks(tracks, shuffle = true) },
                    onPlay = { player.playTracks(tracks) },
                )
            }
            if (tracks.isEmpty()) {
                item(key = "empty") { EmptyPlaylist(canChoose = playlist != null && !library.tracks.isNullOrEmpty(), onChoose = { choosing = true }, onPick = onPick) }
            }
            itemsIndexed(tracks, key = { _, it -> it.id }) { i, track ->
                Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TrackLine(track, current = track.uri == currentUri, Modifier.weight(1f)) { player.playTracks(tracks, i) }
                    if (organizing) {
                        OrganizeButton(R.drawable.ic_expand_less, "Subir ${track.title}", enabled = i > 0) { library.moveInPlaylist(collection.id, track.id, -1) }
                        OrganizeButton(R.drawable.ic_expand_more, "Descer ${track.title}", enabled = i < tracks.lastIndex) { library.moveInPlaylist(collection.id, track.id, 1) }
                        OrganizeButton(R.drawable.ic_close, "Tirar ${track.title} da playlist", enabled = true) { library.removeFromPlaylist(collection.id, track.id) }
                    } else {
                        IconButton(onClick = { actionsFor = track.id }, modifier = Modifier.size(48.dp)) {
                            Icon(painterResource(R.drawable.ic_more_horiz), "Mais ações de ${track.title}", tint = StudioColors.Muted)
                        }
                    }
                }
            }
        }
    }

    tracks.firstOrNull { it.id == actionsFor }?.let { track ->
        TrackActions(track, player, onRemove = playlist?.let { { library.removeFromPlaylist(it.id, track.id) } }, onDismiss = { actionsFor = null })
    }
    if (menu) {
        Sheet(collection.name, onDismiss = { menu = false }) {
            if (playlist != null) {
                OptionRow(R.drawable.ic_add, "Adicionar músicas", "Escolher entre as que já estão no app") {
                    menu = false
                    choosing = true
                }
            }
            OptionRow(R.drawable.ic_folder, "Adicionar do celular", "O app guarda uma cópia da música") {
                menu = false
                onPick()
            }
            if (playlist != null && tracks.size > 1) {
                OptionRow(R.drawable.ic_list, "Organizar", "Subir, descer e tirar músicas") {
                    menu = false
                    wantsOrganize = true
                }
            }
            if (playlist != null) {
                OptionRow(R.drawable.ic_edit, "Editar", if (playlist.isFavorites) "Nome, cor e capa" else "Nome, cor, capa ou excluir") {
                    menu = false
                    onEdit()
                }
            }
        }
    }
    if (choosing && playlist != null) {
        TrackPicker(playlist, library.tracks.orEmpty(), onConfirm = {
            library.addToPlaylist(playlist.id, it)
            choosing = false
        }, onDismiss = { choosing = false })
    }
}

@Composable
private fun DetailHeader(collection: Collection, onBack: () -> Unit, onMenu: () -> Unit, onShuffle: () -> Unit, onPlay: () -> Unit) {
    val wide = LocalConfiguration.current.screenWidthDp >= 480
    Column(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(collection.color.copy(alpha = 0.25f), Color.Transparent)))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            RoundButton(R.drawable.ic_arrow_back, "Voltar para as playlists", onClick = onBack)
            RoundButton(R.drawable.ic_more_horiz, if (collection.playlist == null) "Mais ações" else "Mais ações da playlist", onClick = onMenu)
        }
        if (wide) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                PlaylistCover(collection, Modifier.size(96.dp))
                DetailTitle(collection, TextAlign.Start, Modifier.weight(1f))
                PlayButtons(collection, onShuffle, onPlay)
            }
        } else {
            PlaylistCover(collection, Modifier.size(144.dp))
            DetailTitle(collection, TextAlign.Center, Modifier.fillMaxWidth().padding(top = 12.dp))
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.weight(1f))
                PlayButtons(collection, onShuffle, onPlay)
            }
        }
    }
}

@Composable
private fun DetailTitle(collection: Collection, align: TextAlign, modifier: Modifier) = Column(modifier) {
    Text(
        collection.name,
        color = StudioColors.Text,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        textAlign = align,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().semantics { heading() },
    )
    Text(LibraryFormat.summary(collection.tracks), color = StudioColors.Muted, fontSize = 13.sp, textAlign = align, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun PlayButtons(collection: Collection, onShuffle: () -> Unit, onPlay: () -> Unit) {
    if (collection.tracks.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundButton(R.drawable.ic_shuffle, "Tocar no aleatório", onClick = onShuffle)
        IconButton(
            onClick = onPlay,
            colors = IconButtonDefaults.iconButtonColors(containerColor = StudioColors.Violet, contentColor = Color.White),
            modifier = Modifier.size(56.dp),
        ) { Icon(painterResource(R.drawable.ic_play), "Tocar tudo", modifier = Modifier.size(30.dp)) }
    }
}

@Composable
private fun RoundButton(icon: Int, label: String, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        colors = IconButtonDefaults.iconButtonColors(containerColor = StudioColors.Card, contentColor = StudioColors.Text),
        modifier = Modifier.size(48.dp),
    ) { Icon(painterResource(icon), label, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun EmptyPlaylist(canChoose: Boolean, onChoose: () -> Unit, onPick: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Esta playlist está vazia", color = StudioColors.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        if (canChoose) {
            Text("Escolha músicas que já estão no app ou traga do celular.", color = StudioColors.Muted, fontSize = 14.sp, textAlign = TextAlign.Center)
            SmallButton("Adicionar músicas", on = true, icon = R.drawable.ic_add, onClick = onChoose)
        }
        SmallButton("Adicionar do celular", icon = R.drawable.ic_folder, onClick = onPick)
    }
}

/** A capa, o nome e o artista de uma música; tocar nela toca a lista a partir dali. */
@Composable
private fun TrackLine(track: LibraryTrack, current: Boolean, modifier: Modifier, onPlay: () -> Unit) {
    Row(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClickLabel = "tocar", role = Role.Button, onClick = onPlay)
            .semantics { if (current) stateDescription = "música atual" }
            .heightIn(min = 60.dp)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumbnail(track.coverPath, 44.dp)
        TrackText(track, if (current) StudioColors.VioletLight else StudioColors.Text, Modifier.weight(1f))
    }
}

@Composable
internal fun TrackText(track: LibraryTrack, color: Color, modifier: Modifier) = Column(modifier) {
    Text(track.title, color = color, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(track.subtitle, color = StudioColors.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** O que dá para fazer com uma música. Favoritar, salvar e excluir do aparelho chegam na N5.2d. */
@Composable
private fun TrackActions(track: LibraryTrack, player: PlayerConnection, onRemove: (() -> Unit)?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    Sheet(track.title, onDismiss) {
        OptionRow(R.drawable.ic_add, "Adicionar à fila", "Toca depois das que já estão na fila") {
            player.addTrack(track)
            Toast.makeText(context, "Adicionada à fila.", Toast.LENGTH_SHORT).show()
            onDismiss()
        }
        if (onRemove != null) {
            OptionRow(R.drawable.ic_close, "Tirar da playlist", "A música continua no app") {
                onRemove()
                onDismiss()
            }
        }
    }
}
