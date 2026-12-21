package com.slowcore.nativo.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.nativo.R
import com.slowcore.nativo.download.Downloads
import com.slowcore.nativo.library.LibraryFormat
import com.slowcore.nativo.library.MusicLibrary
import com.slowcore.nativo.online.OnlineWeb
import com.slowcore.studio.OnlineSource
import com.slowcore.studio.playlist.PersonalPlaylistManager
import com.slowcore.studio.playlist.YouTubeCookieExporter
import com.slowcore.studio.playlist.DownloadProgressState
import com.slowcore.studio.playlist.DownloadStage

/** Baixar por link (N5.2f), como em `PlaylistDownloadBox.tsx`: andamento, cancelar, resultado e atualizar o baixador. */
@Composable
internal fun DownloadSheet(library: MusicLibrary, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val status = Downloads.status
    var link by rememberSaveable { mutableStateOf("") }
    val download = rememberAskNotifications {
        Downloads.start(context, link.trim())
    }
    // a música já está no app: o campo fica livre para o próximo link (num erro, o link continua lá)
    LaunchedEffect(status.trackId) { if (status.trackId != null) link = "" }
    DisposableEffect(Unit) {
        Downloads.watched = true
        onDispose { Downloads.watched = false }
    }
    Sheet(
        "Baixar do YouTube",
        onDismiss = {
            Downloads.clear()
            onDismiss()
        },
    ) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (status.busy) {
                Text(status.message, color = StudioColors.Text, fontSize = 15.sp)
                DownloadBar(status)
                Hint("Pode fechar esta janela ou sair do app: continua sozinho.")
                // a atualização do baixador não para no meio
                if (status.stage != DownloadStage.UPDATING_ENGINE) SmallButton("Cancelar", icon = R.drawable.ic_close) { Downloads.cancel() }
                return@Column
            }
            val start = { if (link.isNotBlank()) download() }
            Field(link, "Link do YouTube ou YouTube Music", Modifier.fillMaxWidth(), KeyboardType.Uri, onDone = start) { link = it }
            MainButton("Baixar", enabled = link.isNotBlank(), onClick = start)
            if (status.message.isNotEmpty()) {
                Text(
                    status.message,
                    color = if (status.stage == DownloadStage.ERROR) Danger else StudioColors.VioletLight,
                    fontSize = 14.sp,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            status.trackId?.let { AddToPlaylist(it, library) }
            YouTubeAccount(onSignIn = {
                Downloads.clear()
                onDismiss()
                OnlineWeb.open(OnlineSource.YOUTUBE)
                OnlineWeb.onSwitchTab?.invoke("online")
            })
            SmallButton("Atualizar baixador", icon = R.drawable.ic_download) { Downloads.updateEngine(context) }
            Hint("Se o YouTube recusar uma música, atualize o baixador e tente de novo.")
        }
    }
}

/** As playlists, para pôr nelas a música que acabou de baixar. */
@Composable
private fun AddToPlaylist(trackId: String, library: MusicLibrary) {
    var open by rememberSaveable(trackId) { mutableStateOf(false) }
    if (!open) {
        SmallButton("Adicionar a uma playlist", icon = R.drawable.ic_add) { open = true }
        return
    }
    Hint("Adicionar a:")
    PlaylistChoices(trackId, library)
}

/** Cada playlist numa linha; a que já tem a música fica marcada. */
@Composable
internal fun PlaylistChoices(trackId: String, library: MusicLibrary) {
    library.playlists.forEach { playlist ->
        val inside = playlist.tracks.any { it.id == trackId }
        OptionRow(
            if (inside) R.drawable.ic_check else R.drawable.ic_tab_playlists,
            playlist.name,
            if (inside) "A música está nesta playlist" else LibraryFormat.count(playlist.tracks.size),
        ) { if (!inside) library.addToPlaylist(playlist.id, listOf(trackId)) }
    }
}

/**
 * N5.6e: a conta do YouTube nos downloads, como em `PlaylistDownloadBox.tsx`. Entrar é na própria página do YouTube,
 * na aba Online (o app nunca vê a senha); o baixador usa só os cookies dessa página.
 */
@Composable
private fun YouTubeAccount(onSignIn: () -> Unit) {
    val context = LocalContext.current
    val loggedIn = remember { YouTubeCookieExporter.isLoggedIn() }
    var useAccount by remember { mutableStateOf(PersonalPlaylistManager.isUseYouTubeAccountEnabled(context)) }
    if (loggedIn) {
        SwitchRow("Usar minha conta do YouTube", "Conta conectada: qualidade máxima quando houver", useAccount) {
            useAccount = it
            PersonalPlaylistManager.setUseYouTubeAccountEnabled(context, it)
        }
    } else {
        Hint("Se você tem YouTube Premium, entre na sua conta para baixar na qualidade máxima.")
        SmallButton("Entrar no YouTube", onClick = onSignIn)
    }
}

/** O andamento em cima das playlists, com a janela fechada; tocar abre a janela de novo. */
@Composable
internal fun DownloadRow(status: DownloadProgressState, onOpen: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "ver o download", role = Role.Button, onClick = onOpen)
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(status.message, color = StudioColors.Text, fontSize = 14.sp)
        DownloadBar(status)
    }
}

/** Sem porcentagem ainda, a barra só mostra que está trabalhando. */
@Composable
private fun DownloadBar(status: DownloadProgressState) {
    val bar = Modifier.fillMaxWidth()
    if (status.progressPercent > 0) {
        LinearProgressIndicator({ status.progressPercent / 100f }, bar, color = StudioColors.Violet, trackColor = StudioColors.Border)
    } else {
        LinearProgressIndicator(bar, color = StudioColors.Violet, trackColor = StudioColors.Border)
    }
}
