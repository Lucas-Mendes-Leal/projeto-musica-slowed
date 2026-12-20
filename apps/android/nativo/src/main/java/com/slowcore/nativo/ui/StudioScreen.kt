package com.slowcore.nativo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.core.presets.AmbienceMix
import com.slowcore.core.presets.CustomPreset
import com.slowcore.core.presets.PresetCatalog
import com.slowcore.core.presets.PresetDefinition
import com.slowcore.nativo.R
import com.slowcore.nativo.library.MusicLibrary
import com.slowcore.nativo.playback.EffectChoice
import com.slowcore.nativo.playback.PlayerConnection
import com.slowcore.nativo.playback.PlayerUiState
import com.slowcore.nativo.playback.SpeedChoice

/** As partes do Estúdio, como no app antigo. */
private enum class StudioTab(val label: String) { Presets("Presets"), Adjust("Ajuste"), Export("Exportar") }

/**
 * A aba Estúdio (N5.3), como em `MobileStudioView.tsx`: escolher o efeito com a música tocando. Cada toque já vale
 * e fica guardado; sem música, vale para a próxima que tocar.
 */
@Composable
fun StudioScreen(connection: PlayerConnection, library: MusicLibrary, onOpenPlaylists: () -> Unit) {
    val state = connection.state
    var tab by rememberSaveable { mutableStateOf(StudioTab.Presets) }
    // N5.3c: o preset salvo que está sendo alterado; se outro efeito entrar no lugar, a alteração para de valer
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    val editing = library.presets.firstOrNull { it.id == editingId }
        ?.takeIf { state.isCustom || state.saved?.id == it.id }
    var saving by rememberSaveable { mutableStateOf(false) }
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }
    val choose = { pick: PlayerConnection.() -> Unit ->
        editingId = null
        connection.pick()
    }
    val header: @Composable () -> Unit = {
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            StudioTitle(state)
            StudioTabs(tab) { tab = it }
            if (state.connected && !state.hasQueue) {
                Panel {
                    Hint("Sem música tocando. Escolha uma para ouvir os efeitos ao vivo.")
                    SmallButton("Abrir Playlists", icon = AppTab.Playlists.icon, onClick = onOpenPlaylists)
                }
            }
        }
    }
    when (tab) {
        StudioTab.Presets -> Presets(
            state,
            library.presets,
            choose,
            onAdjust = { tab = StudioTab.Adjust },
            onSave = { editingId = null; saving = true },
            onEdit = { preset ->
                choose { setEffect(state.effect.withSaved(preset)) }
                editingId = preset.id
                tab = StudioTab.Adjust
            },
            onDelete = { deletingId = it.id },
            header,
        )
        StudioTab.Export -> ScrollingTab {
            header()
            ExportTab(state, connection, library)
        }
        StudioTab.Adjust -> ScrollingTab {
            header()
            Panel { AutoSection(state, connection) }
            if (editing != null) {
                EditingPanel(editing, onSave = { saving = true }, onCancel = { choose { setEffect(state.effect.withSaved(editing)) } })
            }
            FineTunePanel(state, connection, onSave = { saving = true }.takeIf { editing == null })
        }
    }
    if (saving) {
        PresetForm(
            editing,
            state.settings,
            library,
            onSaved = {
                choose { setEffect(this.state.effect.withSaved(it)) }
                saving = false
            },
            onDismiss = { saving = false },
        )
    }
    library.presets.firstOrNull { it.id == deletingId }?.let { preset ->
        DeletePresetSheet(
            preset,
            playing = state.saved?.id == preset.id,
            playlists = library.playlists.filter { it.choice?.saved?.id == preset.id }.map { it.name },
            onDelete = {
                library.deletePreset(preset.id) {
                    val now = connection.state.effect
                    if (now.saved?.id == preset.id) connection.setEffect(now.detached())
                }
                deletingId = null
            },
            onDismiss = { deletingId = null },
        )
    }
}

@Composable
private fun ScrollingTab(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier
        .fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp)
        .padding(bottom = 16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    content = content,
)

/** O título e, ao lado, o efeito de agora: ele continua à vista mesmo com outro filtro. */
@Composable
private fun StudioTitle(state: PlayerUiState) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "Estúdio",
            color = StudioColors.Text,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            state.effectLabel,
            color = effectColor(state),
            fontSize = 14.sp,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun StudioTabs(selected: StudioTab, onSelect: (StudioTab) -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .background(StudioColors.Card, shape)
            .border(1.dp, StudioColors.Border, shape)
            .padding(4.dp)
            .selectableGroup(),
    ) {
        StudioTab.entries.forEach { tab ->
            val on = tab == selected
            Text(
                tab.label,
                color = if (on) Color.White else StudioColors.Muted,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (on) StudioColors.Violet else Color.Transparent)
                    .selectable(selected = on, role = Role.Tab) { onSelect(tab) }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 8.dp, vertical = 14.dp),
            )
        }
    }
}

/**
 * As velocidades, os salvos, os ambientes para misturar e os cartões dos ambientes. No app antigo a mistura fica depois
 * dos 19 cartões; aqui vem logo abaixo do que pode ser misturado. Os salvos ficam antes dela: um de Ambiente esconde os
 * botões da mistura, e a lista não pode andar debaixo do dedo.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Presets(
    state: PlayerUiState,
    saved: List<CustomPreset>,
    choose: (PlayerConnection.() -> Unit) -> Unit,
    onAdjust: () -> Unit,
    onSave: () -> Unit,
    onEdit: (CustomPreset) -> Unit,
    onDelete: (CustomPreset) -> Unit,
    header: @Composable () -> Unit,
) {
    var filter by rememberSaveable { mutableStateOf(PresetFilter.All) }
    val effect = state.effect
    val (ambiences, speeds) = PresetCatalog.presets.filter(filter::accepts).partition { AmbienceMix.isAmbience(it.id) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 148.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        wide("topo") { header() }
        wide("filtros") {
            FlowRow(
                Modifier.padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PresetFilter.entries.forEach { SmallButton(it.label, on = it == filter) { filter = it } }
            }
        }
        items(speeds, key = { it.id }) { preset ->
            val on = if (preset.id == SpeedChoice.NORMAL) effect.isOriginal else effect.fromCatalog && preset.id == effect.speedId
            PresetCard(preset, on, state.rate.takeIf { on && effect.followsRhythm }) { choose { setSpeed(preset.id) } }
        }
        if (filter == PresetFilter.All || effect.isCustom) {
            item("personalizado") {
                EffectCard(
                    title = EffectChoice.CUSTOM_TITLE,
                    summary = if (effect.isCustom) FineTune.summary(state.settings) else "Seu ajuste",
                    color = StudioColors.Fuchsia,
                    on = effect.isCustom,
                    onClick = onAdjust,
                )
            }
        }
        val shown = saved.filter(filter::accepts)
        if (filter == PresetFilter.All || shown.isNotEmpty()) {
            wide("salvos") {
                Row(
                    Modifier.padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) { SectionTitle("Seus salvos") }
                    SmallButton("Salvar o atual", icon = R.drawable.ic_add, spoken = "Salvar o som de agora como um preset seu", onClick = onSave)
                }
            }
            if (shown.isEmpty()) wide("sem salvos") { Hint("Guarde o som de agora com um nome, para usar de novo e nas playlists.") }
            items(shown, key = { "salvo " + it.id }, span = { GridItemSpan(maxLineSpan) }) { preset ->
                SavedPresetRow(
                    preset,
                    on = effect.saved?.id == preset.id,
                    onApply = { choose { setEffect(effect.withSaved(preset)) } },
                    onEdit = { onEdit(preset) },
                    onDelete = { onDelete(preset) },
                )
            }
        }
        wide("misturar") {
            Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTitle("Misturar com ambiente (até 2)")
                when {
                    effect.canMix -> Column { AmbienceChips(effect, onNone = { choose { setEffect(effect.withoutAmbiences()) } }, onToggle = { id -> choose { toggleAmbience(id) } }) }
                    effect.isCustom -> Hint("Para misturar, escolha uma velocidade ou salve este ajuste como Slowed ou Acelerados.")
                    else -> Hint("“${effect.saved?.name}” é da categoria Ambiente e não mistura. Para misturar, escolha uma velocidade.")
                }
            }
        }
        if (ambiences.isNotEmpty()) {
            wide("sozinho") { SectionTitle("Só o ambiente") }
            items(ambiences, key = { it.id }) { preset ->
                val on = effect.fromCatalog && !effect.hasSpeed && preset.id in effect.ambiences
                PresetCard(preset, on, state.rate.takeIf { on && effect.followsRhythm }) { choose { setEffect(effect.only(preset.id)) } }
            }
        }
    }
}

private fun LazyGridScope.wide(key: String, content: @Composable () -> Unit) = item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

@Composable
private fun SectionTitle(text: String) =
    Text(text, color = StudioColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })

@Composable
private fun PresetCard(preset: PresetDefinition, on: Boolean, rate: Double?, onClick: () -> Unit) {
    EffectCard(preset.shortLabel, PresetText.summary(preset, rate), familyColor(preset.family), on, onClick = onClick)
}

internal fun familyColor(family: String): Color = when (family) {
    "slowed" -> StudioColors.Violet
    "nightcore" -> StudioColors.Cyan
    "atmospheric" -> StudioColors.Indigo
    else -> StudioColors.Muted
}

@Composable
internal fun EffectCard(title: String, summary: String, color: Color, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (on) color.copy(alpha = 0.18f) else StudioColors.Card)
            .border(if (on) 2.dp else 1.dp, if (on) color else StudioColors.Border, shape)
            .selectable(selected = on, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        // a largura toda e sem espaço extra entre as letras: "Personalizado" quebrava no meio com a letra grande
        Text(title, color = StudioColors.Text, fontSize = 15.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(summary, color = StudioColors.Muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (on) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = StudioColors.Text, modifier = Modifier.size(18.dp))
        }
    }
}
