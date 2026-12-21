package com.slowcore.nativo.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.slowcore.nativo.R
import com.slowcore.nativo.download.Downloads
import com.slowcore.nativo.library.LibraryFormat
import com.slowcore.nativo.library.MusicLibrary
import com.slowcore.nativo.online.IncomingLink
import com.slowcore.nativo.online.OnlineWeb
import com.slowcore.studio.OnlineBarChip
import com.slowcore.studio.OnlineSource
import com.slowcore.studio.SharedTarget
import com.slowcore.studio.SharedUrlParser
import com.slowcore.studio.playlist.PlaylistCollectionStore
import com.slowcore.studio.playlist.YouTubeUrlValidator
import com.slowcore.studio.playlist.YouTubeValidationResult

/**
 * N5.6a: a aba Online. Fica montada depois da primeira visita, escondida nas outras abas,
 * para o site seguir tocando (como no app antigo, que deixa a página escondida).
 */
@Composable
internal fun OnlineScreen(visible: Boolean) {
    val activity = LocalActivity.current ?: return
    BackHandler(enabled = visible && OnlineWeb.canGoBack) { OnlineWeb.goBack() }
    LaunchedEffect(visible, OnlineWeb.generation) {
        OnlineWeb.tabVisible = visible
        if (visible) OnlineWeb.ensureLoaded()
        OnlineWeb.syncSuspension()
    }
    Column(Modifier.fillMaxSize()) {
        if (visible) OnlineBar()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            key(OnlineWeb.generation) {
                // a moldura guarda o tamanho da página escondida, como no app antigo; sem ela o Compose
                // mede a página como 0x0 e o YouTube pausa o vídeo
                AndroidView(
                    factory = { ctx ->
                        FrameLayout(ctx).apply {
                            addView(OnlineWeb.attach(activity), ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                        }
                    },
                    update = { it.getChildAt(0)?.visibility = if (visible) View.VISIBLE else View.GONE },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

/** N5.6c: a barra de sites do app antigo (uma linha, "Link" para o resto, e dá para esconder). */
@Composable
private fun OnlineBar() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(BAR_PREFS, Context.MODE_PRIVATE) }
    var collapsed by remember { mutableStateOf(prefs.getBoolean(KEY_COLLAPSED, false)) }
    var linkOpen by rememberSaveable { mutableStateOf(false) }
    var typed by rememberSaveable { mutableStateOf("") }
    var drmService by rememberSaveable { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val linkField = remember { FocusRequester() }
    LaunchedEffect(linkOpen, collapsed) { if (linkOpen && !collapsed) linkField.requestFocus() } // como no app antigo: já pronto para colar
    fun setCollapsed(value: Boolean) {
        collapsed = value
        if (value) linkOpen = false
        prefs.edit().putBoolean(KEY_COLLAPSED, value).apply()
    }
    fun openTyped() {
        when (val target = SharedUrlParser.parseUserInput(typed)) {
            is SharedTarget.YouTubeMobile -> OnlineWeb.openUrl(OnlineSource.YOUTUBE, target.url)
            is SharedTarget.YouTubeMusic -> OnlineWeb.openUrl(OnlineSource.YT_MUSIC, target.url)
            is SharedTarget.WebPlayer -> OnlineWeb.openUrl(OnlineSource.LINKS, target.url)
            is SharedTarget.DrmRestricted -> drmService = target.serviceName
            SharedTarget.Invalid -> {
                Toast.makeText(context, "Nenhum link de áudio ou vídeo válido.", Toast.LENGTH_SHORT).show()
                return
            }
        }
        linkOpen = false
        focus.clearFocus()
    }
    val active = OnlineBarChip.activeFor(OnlineWeb.source, OnlineWeb.lastLinkUrl)
    if (collapsed) {
        val site = OnlineBarChip.collapsedLabel(OnlineWeb.source, OnlineWeb.lastLinkUrl)
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 40.dp)
                .clickable { setCollapsed(false) }
                .semantics(mergeDescendants = true) { contentDescription = "Mostrar barra de sites ($site)" }
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(site, color = StudioColors.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Icon(painterResource(R.drawable.ic_expand_more), contentDescription = null, tint = StudioColors.Muted)
        }
    } else {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OnlineBarChip.entries.forEach { chip ->
                    val on = if (chip == OnlineBarChip.LINK) linkOpen || active == chip else active == chip
                    SmallButton(chip.label, on = on) {
                        when (chip) {
                            OnlineBarChip.YOUTUBE -> OnlineWeb.open(OnlineSource.YOUTUBE)
                            OnlineBarChip.YT_MUSIC -> OnlineWeb.open(OnlineSource.YT_MUSIC)
                            OnlineBarChip.SOUNDCLOUD -> OnlineWeb.openLinkSite(chip, OnlineWeb.SOUNDCLOUD_URL)
                            OnlineBarChip.BANDCAMP -> OnlineWeb.openLinkSite(chip, OnlineWeb.BANDCAMP_URL)
                            OnlineBarChip.LINK -> linkOpen = !linkOpen
                        }
                        if (chip != OnlineBarChip.LINK) linkOpen = false
                    }
                }
            }
            IconButton(onClick = { setCollapsed(true) }) {
                Icon(painterResource(R.drawable.ic_expand_less), contentDescription = "Esconder barra de sites", tint = StudioColors.Muted)
            }
        }
        if (linkOpen) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it.take(2000) },
                    singleLine = true,
                    label = { Text("Link do site") },
                    placeholder = { Text("SoundCloud, Bandcamp, YouTube...") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { openTyped() }),
                    colors = fieldColors(),
                    modifier = Modifier.weight(1f).focusRequester(linkField),
                )
                SmallButton("Abrir", on = true, enabled = typed.isNotBlank()) { openTyped() }
            }
        }
    }
    HorizontalDivider(color = StudioColors.Border, thickness = 1.dp)
    drmService?.let { service -> DrmSheet(service, onDismiss = { drmService = null }) { OnlineWeb.onSwitchTab?.invoke("local") } }
}

/** Sites com DRM (Spotify e outros): o porquê e o caminho que funciona. */
@Composable
private fun DrmSheet(service: String, onDismiss: () -> Unit, onPlayer: () -> Unit) {
    Sheet("$service usa DRM", onDismiss = onDismiss) {
        Text(
            "Serviços com DRM (proteção contra cópia) não deixam mudar a velocidade por fora, e o SlowCore não quebra essa proteção.\n\n" +
                "Para Slowed + Reverb ou Nightcore de verdade, use suas músicas no Player ou links do YouTube, YouTube Music, SoundCloud ou Bandcamp.",
            color = StudioColors.Text,
            fontSize = 15.sp,
        )
        MainButton("Ir para o Player", enabled = true) {
            onDismiss()
            onPlayer()
        }
        SmallButton("Entendi", onClick = onDismiss)
    }
}

/** N5.6e: "Adicionar a uma playlist" do painel do site, para a música aberta que já foi baixada. */
@Composable
internal fun SiteAddToPlaylistSheet(library: MusicLibrary) {
    val trackId = OnlineWeb.addToPlaylistTrackId ?: return
    val title = library.tracks?.firstOrNull { it.id == trackId }?.title
    Sheet("Adicionar a uma playlist", onDismiss = { OnlineWeb.addToPlaylistTrackId = null }) {
        title?.let { Hint(it) }
        if (library.playlists.isEmpty()) Hint("Ainda não há playlists. Crie uma na aba Playlists.")
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            PlaylistChoices(trackId, library)
            NewPlaylistWith(trackId, library)
        }
        SmallButton("Pronto") { OnlineWeb.addToPlaylistTrackId = null }
    }
}

/** Como no app antigo: criar a playlist ali mesmo, já com a música. */
@Composable
private fun NewPlaylistWith(trackId: String, library: MusicLibrary) {
    var name by rememberSaveable(trackId) { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun create() {
        if (PlaylistCollectionStore.sanitizeName(name).isEmpty()) {
            error = "Digite um nome para a playlist."
            return
        }
        if (saving) return // dois toques rápidos criariam duas playlists
        saving = true
        library.savePlaylist(null, name, PlaylistCollectionStore.DEFAULT_COLOR, "") { id ->
            saving = false
            if (id == null) {
                error = LibraryFormat.SAVE_FAILED
                return@savePlaylist
            }
            library.addToPlaylist(id, listOf(trackId))
            name = ""
            error = null
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Field(name, "Nova playlist", Modifier.weight(1f), KeyboardType.Text, error = error != null, onDone = ::create) {
            name = it
            error = null
        }
        SmallButton("Criar", enabled = name.isNotBlank() && !saving, onClick = ::create)
    }
    error?.let { Text(it, color = StudioColors.Amber, fontSize = 13.sp) }
}

/**
 * N5.6d: o que fazer com um link compartilhado, como no app antigo: um vídeo do YouTube pergunta se é para ouvir ou
 * baixar; os outros tocadores abrem na aba Online; DRM explica; o resto avisa.
 */
@Composable
internal fun SharedLinkSheets(onTab: (AppTab) -> Unit) {
    val context = LocalContext.current
    val target = IncomingLink.target ?: return
    val youtube = when (target) {
        is SharedTarget.YouTubeMobile -> OnlineSource.YOUTUBE to target.url
        is SharedTarget.YouTubeMusic -> OnlineSource.YT_MUSIC to target.url
        else -> null
    }
    val askYouTube = youtube != null && YouTubeUrlValidator.validate(youtube.second) is YouTubeValidationResult.Valid
    fun openHere(source: OnlineSource, url: String) {
        IncomingLink.done()
        OnlineWeb.openUrl(source, url)
        onTab(AppTab.Online)
    }
    LaunchedEffect(target) {
        when {
            askYouTube || target is SharedTarget.DrmRestricted -> Unit
            youtube != null -> openHere(youtube.first, youtube.second)
            target is SharedTarget.WebPlayer -> openHere(OnlineSource.LINKS, target.url)
            else -> {
                IncomingLink.done()
                Toast.makeText(context, "Nenhum link de áudio ou vídeo válido no que foi compartilhado.", Toast.LENGTH_LONG).show()
            }
        }
    }
    if (target is SharedTarget.DrmRestricted) {
        DrmSheet(target.serviceName, onDismiss = IncomingLink::done) { onTab(AppTab.Player) }
    } else if (askYouTube && youtube != null) {
        Sheet("Link do YouTube recebido", onDismiss = IncomingLink::done) {
            Text("Quer ouvir agora no SlowCore ou baixar a música para o celular?", color = StudioColors.Text, fontSize = 15.sp)
            MainButton("Ouvir na aba Online", enabled = true) { openHere(youtube.first, youtube.second) }
            SmallButton("Baixar música") {
                IncomingLink.done()
                Downloads.start(context, youtube.second)
                onTab(AppTab.Playlists)
            }
            SmallButton("Cancelar", onClick = IncomingLink::done)
        }
    }
}

private const val BAR_PREFS = "online_bar"
private const val KEY_COLLAPSED = "collapsed"
