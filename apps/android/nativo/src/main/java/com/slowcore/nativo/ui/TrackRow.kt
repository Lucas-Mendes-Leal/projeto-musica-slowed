package com.slowcore.nativo.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.nativo.R
import com.slowcore.nativo.online.SiteHandoff
import com.slowcore.nativo.library.LibraryTrack
import com.slowcore.nativo.library.MusicLibrary
import com.slowcore.nativo.playback.PlayerConnection

/** Uma música nas listas da biblioteca: tocar, o coração das Favoritas e "…". [organize] troca os dois últimos. */
@Composable
internal fun TrackRow(
    track: LibraryTrack,
    current: Boolean,
    favorite: Boolean,
    modifier: Modifier = Modifier,
    subtitle: String = track.subtitle,
    onPlay: () -> Unit,
    onMore: () -> Unit,
    organize: (@Composable () -> Unit)? = null,
) {
    // quem tocou num resultado da busca já achou o que queria: o teclado sai da frente
    val focus = LocalFocusManager.current
    val act = { action: () -> Unit ->
        focus.clearFocus()
        action()
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClickLabel = "tocar", role = Role.Button) { act(onPlay) }
                .semantics { if (current) stateDescription = "música atual" }
                .heightIn(min = 60.dp)
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Thumbnail(track.coverPath, 44.dp)
            TrackText(track, if (current) StudioColors.VioletLight else StudioColors.Text, Modifier.weight(1f), subtitle)
            if (favorite && organize == null) {
                Icon(painterResource(R.drawable.ic_favorite), "nas Favoritas", tint = FavoritePink, modifier = Modifier.size(16.dp))
            }
        }
        if (organize != null) {
            organize()
        } else {
            IconButton(onClick = { act(onMore) }, modifier = Modifier.size(48.dp)) {
                Icon(painterResource(R.drawable.ic_more_horiz), "Mais ações de ${track.title}", tint = StudioColors.Muted)
            }
        }
    }
}

@Composable
internal fun TrackText(track: LibraryTrack, color: Color, modifier: Modifier, subtitle: String = track.subtitle) = Column(modifier) {
    Text(track.title, color = color, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(subtitle, color = StudioColors.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

private val FavoritePink = Color(0xFFEC4899)

/**
 * O que dá para fazer com uma música (N5.2d). Dentro de uma playlist criada, [playlistId], dá para tirar dela; fora,
 * para excluir do aparelho. Como no app antigo, nunca os dois juntos: um toque errado não apaga a música.
 */
@Composable
internal fun TrackActions(
    track: LibraryTrack,
    favorite: Boolean,
    playlistId: String?,
    library: MusicLibrary,
    player: PlayerConnection,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var deleting by rememberSaveable { mutableStateOf(false) }
    val act = { action: () -> Unit ->
        action()
        onDismiss()
    }
    Sheet(track.title, onDismiss) {
        if (deleting) {
            Text(
                "Excluir do aparelho? O arquivo guardado no app é apagado e a música sai da fila e de todas as playlists. Não dá para desfazer.",
                color = StudioColors.Text,
                fontSize = 14.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("Excluir a música", on = true, color = Danger, icon = R.drawable.ic_delete) {
                    act { library.deleteTrack(track.id) { player.removeTrack(track.uri) } }
                }
                SmallButton("Cancelar") { deleting = false }
            }
            return@Sheet
        }
        // com o celular deitado não cabe tudo
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OptionRow(
                R.drawable.ic_favorite,
                if (favorite) "Tirar de Favoritas" else "Favoritar",
                if (favorite) "A música continua no app" else "Vai para o fim de Favoritas",
            ) { act { library.toggleFavorite(track.id) } }
            OptionRow(R.drawable.ic_add, "Adicionar à fila", "Toca depois das que já estão na fila") {
                act {
                    player.addTrack(track)
                    Toast.makeText(context, "Adicionada à fila.", Toast.LENGTH_SHORT).show()
                }
            }
            RadioRow(track.videoId, track.title, track.author, onDismiss)
            OptionRow(R.drawable.ic_download, "Salvar em Downloads", "Uma cópia para usar em outros apps") {
                act { library.saveToDownloads(track) }
            }
            if (playlistId != null) {
                OptionRow(R.drawable.ic_close, "Tirar da playlist", "A música continua no app") {
                    act { library.removeFromPlaylist(playlistId, track.id) }
                }
            } else {
                OptionRow(R.drawable.ic_delete, "Excluir do aparelho", "Apaga o arquivo guardado no app", color = Danger) { deleting = true }
            }
        }
    }
}

/** "Rádio desta música", no "…" da música e no Mais do Player (N7.1b); some quando não dá para procurar por ela. */
@Composable
internal fun RadioRow(videoId: String?, title: String, artist: String?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    if (SiteHandoff.radio(videoId, title, artist) == null) return
    OptionRow(R.drawable.ic_radio, "Rádio desta música", "Abre no YouTube Music da aba Online, com o efeito do Player") {
        // o efeito é o da hora do toque
        SiteHandoff.radio(videoId, title, artist)?.let { radio ->
            SiteHandoff.open(context, radio, if (radio.videoId != null) "Abrindo rádio desta música no YT Music…" else "Buscando esta música no YT Music…")
        }
        onDismiss()
    }
}
