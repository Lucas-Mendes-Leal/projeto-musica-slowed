package com.slowcore.nativo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.slowcore.core.presets.PresetCatalog
import com.slowcore.nativo.library.LibraryPlaylist
import com.slowcore.nativo.library.MusicLibrary
import com.slowcore.nativo.library.PlaylistEffects
import com.slowcore.nativo.playback.EffectChoice
import com.slowcore.nativo.playback.SpeedChoice

/**
 * O efeito que a playlist guarda (N5.2e), como em `PlaylistEffectPicker.tsx`. Cada toque já fica guardado; o som só
 * muda na próxima vez que a playlist tocar, como no app antigo.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlaylistEffectSheet(playlist: LibraryPlaylist, library: MusicLibrary, onDismiss: () -> Unit) {
    val choice = playlist.choice
    Sheet("Efeito de ${playlist.name}", onDismiss) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Hint("Entra sozinho quando você toca esta playlist.")
            if (playlist.effect != null && choice == null) {
                Hint("O preset desta playlist foi excluído. Ao tocar, fica o efeito atual. Escolha outro abaixo, se quiser.")
            }
            SmallButton(PlaylistEffects.USE_CURRENT, on = playlist.effect == null) { library.setPlaylistSpeed(playlist.id, null) }
            Hint("Velocidade")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SpeedChoice.options.forEach { option ->
                    val name = PresetCatalog.byId(option.id)?.shortLabel ?: option.label
                    SmallButton("$name ${option.rateLabel}", on = choice != null && option.id == choice.speedId && (choice.hasSpeed || choice.isOriginal)) { library.setPlaylistSpeed(playlist.id, option.id) }
                }
            }
            if (library.presets.isNotEmpty()) {
                Hint("Seus salvos")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    library.presets.forEach { preset ->
                        SmallButton(preset.name, on = choice?.saved?.id == preset.id, spoken = "Usar o preset ${preset.name}") { library.setPlaylistSaved(playlist.id, preset.id) }
                    }
                }
            }
            if (choice?.canMix == false) {
                Hint("“${choice.saved?.name}” é da categoria Ambiente e não mistura com outros ambientes.")
            } else if (playlist.effect == null || choice != null) {
                Hint("Ambiente (até 2), com velocidade ou sozinho")
                Column { AmbienceChips(choice ?: EffectChoice(), onToggle = { library.togglePlaylistAmbience(playlist.id, it) }) }
            }
        }
    }
}
