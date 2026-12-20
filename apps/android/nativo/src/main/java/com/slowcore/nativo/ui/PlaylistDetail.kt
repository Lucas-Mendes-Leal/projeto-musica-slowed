package com.slowcore.nativo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.nativo.R
import com.slowcore.nativo.library.LibraryFormat
import com.slowcore.nativo.library.LibrarySearch
import com.slowcore.nativo.library.LibraryTrack
import com.slowcore.nativo.library.MusicLibrary
import com.slowcore.nativo.library.PlaylistEffects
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
    favorites: Set<String>,
) {
    val tracks = collection.tracks
    val playlist = collection.playlist
    // a posição muda duas vezes por segundo; a lista só se redesenha quando muda a música
    val currentUri by remember(player) { derivedStateOf { player.state.currentUri } }
    var actionsFor by rememberSaveable { mutableStateOf<String?>(null) }
    val list = rememberLazyListState() // aqui em cima, para voltar ao mesmo lugar depois da busca
    var menu by rememberSaveable { mutableStateOf(false) }
    var choosingEffect by rememberSaveable { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var wantsOrganize by rememberSaveable { mutableStateOf(false) }
    val organizing = wantsOrganize && playlist != null && tracks.size > 1

    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val closeSearch = {
        searching = false
        query = ""
    }
    val row: @Composable (List<LibraryTrack>, Int, (@Composable () -> Unit)?) -> Unit = { list, i, organize ->
        val track = list[i]
        TrackRow(
            track,
            current = track.uri == currentUri,
            favorite = track.id in favorites,
            modifier = Modifier.padding(start = 16.dp, end = 8.dp),
            onPlay = { player.playTracks(list, i, effect = collection.effect) },
            onMore = { actionsFor = track.id },
            organize = organize,
        )
    }

    BackHandler(searching || organizing) { if (searching) closeSearch() else wantsOrganize = false }
    Column(Modifier.fillMaxSize()) {
        if (searching) {
            // sem a capa grande: com o teclado aberto, os resultados precisam caber
            SearchInside(collection, query, onChange = { query = it }, onClose = closeSearch) { found, i -> row(found, i, null) }
            return@Column
        }
        if (organizing) {
            // fica parada em cima: a lista rola e o "Concluir" continua à mão
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Organizando ${collection.name}", color = StudioColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                SmallButton("Concluir", on = true) { wantsOrganize = false }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 16.dp)) {
            // o cabeçalho sobe junto: com o celular deitado, sobra lugar para as músicas
            item(key = "header") {
                DetailHeader(
                    collection,
                    onBack = onBack,
                    onSearch = { searching = true },
                    onMenu = { menu = true },
                    onEffect = { choosingEffect = true },
                    onShuffle = { player.playTracks(tracks, shuffle = true, effect = collection.effect) },
                    onPlay = { player.playTracks(tracks, effect = collection.effect) },
                )
            }
            if (tracks.isEmpty()) {
                item(key = "empty") { EmptyPlaylist(canChoose = playlist != null && !library.tracks.isNullOrEmpty(), onChoose = { choosing = true }, onPick = onPick) }
            }
            itemsIndexed(tracks, key = { _, it -> it.id }) { i, track ->
                val organize: (@Composable () -> Unit)? = if (!organizing) null else {
                    {
                        OrganizeButton(R.drawable.ic_expand_less, "Subir ${track.title}", enabled = i > 0) { library.moveInPlaylist(collection.id, track.id, -1) }
                        OrganizeButton(R.drawable.ic_expand_more, "Descer ${track.title}", enabled = i < tracks.lastIndex) { library.moveInPlaylist(collection.id, track.id, 1) }
                        OrganizeButton(R.drawable.ic_close, "Tirar ${track.title} da playlist", enabled = true) { library.removeFromPlaylist(collection.id, track.id) }
                    }
                }
                row(tracks, i, organize)
            }
        }
    }

    tracks.firstOrNull { it.id == actionsFor }?.let { track ->
        TrackActions(
            track,
            favorite = track.id in favorites,
            playlistId = playlist?.id,
            library,
            player,
            onDismiss = { actionsFor = null },
        )
    }
    if (menu) {
        Sheet(collection.name, onDismiss = { menu = false }) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
    }
    if (choosingEffect && playlist != null) PlaylistEffectSheet(playlist, library, onDismiss = { choosingEffect = false })
    if (choosing && playlist != null) {
        TrackPicker(playlist, library.tracks.orEmpty(), onConfirm = {
            library.addToPlaylist(playlist.id, it)
            choosing = false
        }, onDismiss = { choosing = false })
    }
}

/** A busca dentro da playlist: tocar num resultado toca os resultados, como no app antigo. */
@Composable
private fun SearchInside(
    collection: Collection,
    query: String,
    onChange: (String) -> Unit,
    onClose: () -> Unit,
    row: @Composable (List<LibraryTrack>, Int) -> Unit,
) {
    val found = remember(collection.tracks, query) { LibrarySearch.Query(query).let { q -> collection.tracks.filter(q::matches) } }
    val focus = remember { FocusRequester() }
    var opened by rememberSaveable { mutableStateOf(false) }
    // o teclado abre junto, mas não de novo ao girar a tela ou voltar para a aba
    LaunchedEffect(Unit) {
        if (!opened) focus.requestFocus()
        opened = true
    }
    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundButton(R.drawable.ic_arrow_back, "Fechar a busca", onClick = onClose)
        SearchField(query, "Buscar em ${collection.name}", Modifier.weight(1f).focusRequester(focus), onChange)
    }
    if (found.isEmpty()) {
        Text(
            LibrarySearch.nothingFound(query),
            color = StudioColors.Muted,
            fontSize = 14.sp,
            modifier = Modifier.padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
    LazyColumn(Modifier.fillMaxSize(), state = key(query) { rememberLazyListState() }, contentPadding = PaddingValues(bottom = 16.dp)) {
        items(found.size, key = { found[it].id }) { row(found, it) }
    }
}

@Composable
private fun DetailHeader(collection: Collection, onBack: () -> Unit, onSearch: () -> Unit, onMenu: () -> Unit, onEffect: () -> Unit, onShuffle: () -> Unit, onPlay: () -> Unit) {
    val wide = LocalConfiguration.current.screenWidthDp >= 480
    Column(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(collection.color.copy(alpha = 0.25f), Color.Transparent)))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoundButton(R.drawable.ic_arrow_back, "Voltar para as playlists", onClick = onBack)
            Spacer(Modifier.weight(1f))
            if (collection.tracks.isNotEmpty()) RoundButton(R.drawable.ic_search, "Buscar na playlist", onClick = onSearch)
            RoundButton(R.drawable.ic_more_horiz, if (collection.playlist == null) "Mais ações" else "Mais ações da playlist", onClick = onMenu)
        }
        if (wide) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                PlaylistCover(collection, Modifier.size(96.dp))
                Column(Modifier.weight(1f)) {
                    DetailTitle(collection, TextAlign.Start, Modifier.fillMaxWidth())
                    EffectOf(collection, onEffect)
                }
                PlayButtons(collection, onShuffle, onPlay)
            }
        } else {
            PlaylistCover(collection, Modifier.size(144.dp))
            DetailTitle(collection, TextAlign.Center, Modifier.fillMaxWidth().padding(top = 12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                // um nome comprido é cortado para não empurrar os botões de tocar
                Box(Modifier.weight(1f)) { EffectOf(collection, onEffect) }
                PlayButtons(collection, onShuffle, onPlay)
            }
        }
    }
}

/** O botão com o efeito guardado na playlist (N5.2e); "Todas as músicas" não guarda um. */
@Composable
private fun EffectOf(collection: Collection, onEffect: () -> Unit) {
    val playlist = collection.playlist ?: return
    val label = PlaylistEffects.label(playlist.effect)
    SmallButton(label ?: PlaylistEffects.USE_CURRENT, on = label != null, icon = R.drawable.ic_speed, spoken = "Efeito da playlist: ${label ?: "usar o atual"}", onClick = onEffect)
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
