package com.slowcore.nativo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.core.presets.AudioSettings
import com.slowcore.core.presets.CustomPreset
import com.slowcore.nativo.R
import com.slowcore.nativo.library.LibraryFormat
import com.slowcore.nativo.library.MusicLibrary

/** N5.3c: um preset salvo na lista do Estúdio, como em `CustomPresetsSection.tsx`: tocar, alterar e excluir. */
@Composable
internal fun SavedPresetRow(preset: CustomPreset, on: Boolean, onApply: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        EffectCard(preset.name, PresetText.summary(preset), familyColor(preset.kind), on, Modifier.weight(1f), onApply)
        OrganizeButton(R.drawable.ic_edit, "Alterar ${preset.name}", enabled = true, onClick = onEdit)
        OrganizeButton(R.drawable.ic_delete, "Excluir ${preset.name}", enabled = true, onClick = onDelete)
    }
}

/** O nome e a categoria de um preset novo ([editing] null) ou alterado, com o som de agora ([settings]). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PresetForm(
    editing: CustomPreset?,
    settings: AudioSettings,
    library: MusicLibrary,
    onSaved: (CustomPreset) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(editing?.name.orEmpty()) }
    var family by rememberSaveable { mutableStateOf(editing?.kind ?: CustomPreset.inferFamily(settings)) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    fun save() {
        if (name.isBlank()) {
            error = "Digite um nome para o preset."
            return
        }
        if (saving) return // dois toques rápidos criariam dois presets
        saving = true
        library.savePreset(editing?.id, name, family, settings) { preset ->
            saving = false
            if (preset != null) onSaved(preset) else error = LibraryFormat.PRESET_FAILED
        }
    }

    Sheet(if (editing == null) "Salvar preset" else "Alterar ${editing.name}", onDismiss) {
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Hint("Guarda o som de agora: " + FineTune.summary(settings))
            Field(name, "Nome do preset", Modifier.fillMaxWidth(), KeyboardType.Text, error = error != null, onDone = ::save) {
                name = it.take(CustomPreset.MAX_NAME_LENGTH)
                error = null
            }
            error?.let { Text(it, color = StudioColors.Amber, fontSize = 13.sp, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            Hint("Categoria")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CustomPreset.families.forEach { id ->
                    val label = PresetText.family(id)
                    SmallButton(label, on = id == family, spoken = "Categoria: $label") { family = id }
                }
            }
            Hint("Os de Slowed e os Acelerados podem misturar até 2 ambientes; os de Ambiente, não.")
        }
        MainButton(if (editing == null) "Salvar" else "Salvar alterações", enabled = !saving, onClick = ::save)
    }
}

/** Antes de excluir: quem usa este preset e o que muda. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DeletePresetSheet(preset: CustomPreset, playing: Boolean, playlists: List<String>, onDelete: () -> Unit, onDismiss: () -> Unit) {
    Sheet("Excluir ${preset.name}?", onDismiss) {
        if (playing) Hint("Ele está em uso agora: o som continua igual, como Personalizado.")
        if (playlists.isNotEmpty()) Hint("Usado em: ${playlists.joinToString(", ")}. Quando tocar, fica o efeito que estiver valendo.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton("Excluir preset", on = true, color = Danger, icon = R.drawable.ic_delete, onClick = onDelete)
            SmallButton("Cancelar", onClick = onDismiss)
        }
    }
}

/** Enquanto um preset salvo está sendo alterado: mexer nos controles e guardar, ou voltar a ele como era. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditingPanel(preset: CustomPreset, onSave: () -> Unit, onCancel: () -> Unit) = Panel {
    Text("Alterando “${preset.name}”", color = StudioColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    Hint("Mexa nos controles ouvindo a música e depois salve.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SmallButton("Salvar alterações", on = true, icon = R.drawable.ic_check, onClick = onSave)
        SmallButton("Cancelar", spoken = "Cancelar a alteração", onClick = onCancel)
    }
}
