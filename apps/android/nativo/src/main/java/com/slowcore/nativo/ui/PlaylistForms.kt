package com.slowcore.nativo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.nativo.R
import com.slowcore.nativo.library.LibraryFormat
import com.slowcore.nativo.library.LibraryPlaylist
import com.slowcore.nativo.library.LibrarySearch
import com.slowcore.nativo.library.LibraryTrack
import com.slowcore.nativo.library.MusicLibrary
import com.slowcore.studio.playlist.PlaylistCollectionStore

/** Criar ([editing] null) ou editar uma playlist, como em `PlaylistFormModal.tsx`. O efeito fica num botão dentro da playlist. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlaylistForm(
    editing: LibraryPlaylist?,
    allTracks: List<LibraryTrack>,
    library: MusicLibrary,
    onSaved: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(editing?.name.orEmpty()) }
    var color by rememberSaveable { mutableStateOf(editing?.color ?: PlaylistCollectionStore.DEFAULT_COLOR) }
    var cover by rememberSaveable { mutableStateOf(editing?.coverTrackId.orEmpty()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    // as músicas da própria playlist primeiro
    val withCover = remember(editing?.tracks, allTracks) { (editing?.tracks.orEmpty() + allTracks).distinctBy { it.id }.filter { it.coverPath != null } }

    fun save() {
        if (PlaylistCollectionStore.sanitizeName(name).isEmpty()) {
            error = "Digite um nome para a playlist."
            return
        }
        if (saving) return // dois toques rápidos criariam duas playlists
        saving = true
        library.savePlaylist(editing?.id, name, color, cover) { id ->
            saving = false
            if (id != null) onSaved(id) else error = LibraryFormat.SAVE_FAILED
        }
    }

    Sheet(if (editing == null) "Nova playlist" else "Editar ${editing.name}", onDismiss) {
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Field(name, "Nome da playlist", Modifier.fillMaxWidth(), KeyboardType.Text, error = error != null, onDone = ::save) {
                name = it.take(PlaylistCollectionStore.MAX_NAME_LENGTH)
                error = null
            }
            error?.let { Text(it, color = StudioColors.Amber, fontSize = 13.sp, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }

            Hint("Cor")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                COLORS.forEach { (hex, label) ->
                    val selected = hex == color
                    val shape = RoundedCornerShape(12.dp)
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(shape)
                            .background(playlistColor(hex))
                            .border(2.dp, if (selected) Color.White else Color.Transparent, shape)
                            .selectable(selected, role = Role.RadioButton) { color = hex }
                            .semantics { contentDescription = label },
                        contentAlignment = Alignment.Center,
                    ) { if (selected) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = Color.White) }
                }
            }

            Hint("Capa")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "auto") { SmallButton("Automática", on = cover.isEmpty(), spoken = "Capa automática, com as músicas da playlist") { cover = "" } }
                items(withCover, key = { it.id }) { track ->
                    val selected = cover == track.id
                    val shape = RoundedCornerShape(8.dp)
                    Box(
                        Modifier
                            .clip(shape)
                            .border(2.dp, if (selected) Color.White else Color.Transparent, shape)
                            .selectable(selected, role = Role.RadioButton) { cover = track.id }
                            .semantics { contentDescription = "Usar a capa de ${track.title}" },
                    ) { Thumbnail(track.coverPath, 48.dp) }
                }
            }

            if (editing != null && !editing.isFavorites) {
                if (deleting) {
                    Text("Apagar só a playlist? As músicas continuam no aparelho.", color = StudioColors.Text, fontSize = 14.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmallButton("Excluir a playlist", on = true, color = Danger, icon = R.drawable.ic_delete) {
                            library.deletePlaylist(editing.id)
                            onDismiss()
                        }
                        SmallButton("Cancelar") { deleting = false }
                    }
                } else {
                    SmallButton("Excluir playlist", color = Danger, icon = R.drawable.ic_delete) { deleting = true }
                }
            }
        }
        MainButton(if (editing == null) "Criar playlist" else "Salvar", enabled = !saving, onClick = ::save)
    }
}

internal val Danger = Color(0xFFF43F5E)

/** As 8 cores do app antigo (`PALETTE_COLORS`), com nome para o leitor de tela. */
private val COLORS = PlaylistCollectionStore.PALETTE_COLORS.zip(listOf("Violeta", "Ciano", "Verde", "Âmbar", "Rosa", "Azul", "Vermelho", "Índigo"))

@Composable
internal fun MainButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = StudioColors.Violet, contentColor = Color.White),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
    ) { Text(label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
}

/** Marcar várias músicas do app e pôr todas na playlist, como em `PlaylistTrackPickerModal.tsx`. */
@Composable
internal fun TrackPicker(playlist: LibraryPlaylist, allTracks: List<LibraryTrack>, onConfirm: (List<String>) -> Unit, onDismiss: () -> Unit) {
    val available = remember(playlist.tracks, allTracks) {
        val inside = playlist.tracks.mapTo(HashSet()) { it.id }
        allTracks.filter { it.id !in inside }
    }
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(available, query) { LibrarySearch.Query(query).let { q -> available.filter(q::matches) } }
    var marked by rememberSaveable { mutableStateOf(ArrayList<String>()) }
    val markedSet = remember(marked) { marked.toHashSet() }
    // entram na ordem da lista, não na dos toques
    val chosen = remember(available, markedSet) { available.filter { it.id in markedSet }.map { it.id } }

    Sheet("Adicionar em ${playlist.name}", onDismiss, actions = {
        // com a busca, "Marcar todas" junta só as que estão à vista
        if ((chosen.isEmpty() || query.isNotBlank()) && shown.any { it.id !in markedSet }) {
            SmallButton("Marcar todas") { marked = ArrayList(markedSet + shown.map { it.id }) }
        }
        if (chosen.isNotEmpty()) SmallButton("Limpar", spoken = "Desmarcar todas") { marked = ArrayList() }
    }) {
        if (available.isEmpty()) {
            Hint("Todas as músicas do app já estão nesta playlist.")
            return@Sheet
        }
        SearchField(query, "Buscar por nome ou artista") { query = it }
        if (shown.isEmpty()) Hint(LibrarySearch.nothingFound(query))
        // com muitas músicas a janela fica na altura toda: não muda de tamanho a cada letra da busca
        LazyColumn(Modifier.weight(1f, fill = available.size > 6), state = key(query) { rememberLazyListState() }) {
            items(shown, key = { it.id }) { track ->
                val checked = track.id in markedSet
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .toggleable(checked, role = Role.Checkbox) { on ->
                            marked = ArrayList(marked).apply { if (on) add(track.id) else remove(track.id) }
                        }
                        .background(if (checked) StudioColors.Violet.copy(alpha = 0.12f) else Color.Transparent)
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val box = RoundedCornerShape(6.dp)
                    Box(
                        Modifier
                            .size(24.dp)
                            .background(if (checked) StudioColors.Violet else Color.Transparent, box)
                            .border(1.5.dp, if (checked) StudioColors.Violet else StudioColors.Muted, box),
                        contentAlignment = Alignment.Center,
                    ) { if (checked) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp)) }
                    Thumbnail(track.coverPath, 40.dp)
                    TrackText(track, StudioColors.Text, Modifier.weight(1f))
                }
            }
        }
        MainButton(if (chosen.isEmpty()) "Adicionar" else "Adicionar ${LibraryFormat.count(chosen.size)}", enabled = chosen.isNotEmpty()) { onConfirm(chosen) }
    }
}
