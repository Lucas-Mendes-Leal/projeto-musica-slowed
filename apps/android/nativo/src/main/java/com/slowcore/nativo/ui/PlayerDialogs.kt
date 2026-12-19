package com.slowcore.nativo.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.core.presets.AutoBpm
import com.slowcore.core.presets.PresetCatalog
import com.slowcore.nativo.playback.EffectChoice
import com.slowcore.nativo.playback.PlayerConnection
import com.slowcore.nativo.playback.PlayerUiState
import com.slowcore.nativo.playback.SpeedChoice

/**
 * N4.2b/N4.6d: provisório até o Estúdio (N5.3). O preset de velocidade e até 2 ambientes, com as
 * regras de mistura do catálogo; a janela fica aberta para escolher os dois.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EffectDialog(state: PlayerUiState, connection: PlayerConnection, onDismiss: () -> Unit) {
    val effect = state.effect
    var why by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Card,
        title = { Text("Efeito", color = StudioColors.Text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                AutoSection(state, connection)
                Spacer(Modifier.height(12.dp))
                Text("Velocidade", color = StudioColors.Muted, fontSize = 14.sp)
                SpeedChoice.options.forEach { option ->
                    val on = option.id == effect.speedId
                    TextButton(onClick = { why = null; connection.setSpeed(option.id) }, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            option.label,
                            color = if (on) StudioColors.VioletLight else StudioColors.Text,
                            fontSize = 16.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Text(if (on && effect.autoActive) SpeedChoice.rateLabel(state.rate ?: option.rate) else option.rateLabel, color = if (on) StudioColors.VioletLight else StudioColors.Muted, fontSize = 16.sp)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text("Ambiente (até 2)", color = StudioColors.Muted, fontSize = 14.sp)
                // o motivo fica logo abaixo do título, à vista mesmo com a lista rolada
                val hint = why ?: EffectChoice.NEEDS_SPEED_REASON.takeIf { !effect.canMix }
                hint?.let { Text(it, color = if (why != null) StudioColors.VioletLight else StudioColors.Muted, fontSize = 13.sp) }
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    EffectChoice.ambienceIds.forEach { id ->
                        val chip = effect.chip(id)
                        val name = PresetCatalog.byId(id)?.shortLabel ?: id
                        AmbienceChip(name, chip.active, chip.disabled) {
                            if (chip.disabled) {
                                why = chip.reason
                            } else {
                                why = null
                                connection.toggleAmbience(id)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar", color = StudioColors.VioletLight) } },
    )
}

/** N4.10b: a chave do Automático, o que ele escolheu para a música e a correção do ritmo (½x, 2x, à mão). */
@Composable
private fun AutoSection(state: PlayerUiState, connection: PlayerConnection) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Automático", color = StudioColors.Text, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = state.auto,
            onCheckedChange = { connection.setAuto(it) },
            colors = SwitchDefaults.colors(checkedTrackColor = StudioColors.Violet),
        )
    }
    Text(state.autoExplanation, color = StudioColors.Muted, fontSize = 13.sp)
    if (!state.effect.autoActive) return
    Spacer(Modifier.height(8.dp))
    Text(state.rhythmLabel, color = StudioColors.Text, fontSize = 14.sp)
    Spacer(Modifier.height(6.dp))
    // o texto segue o ritmo que vale, menos enquanto a pessoa digita
    var typed by remember(state.title, state.effectiveBpm) { mutableStateOf(state.effectiveBpm?.toString().orEmpty()) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BpmButton("½x", "Dividir o ritmo por 2") { connection.halveBpm() }
        BpmButton("2x", "Multiplicar o ritmo por 2") { connection.doubleBpm() }
        OutlinedTextField(
            value = typed,
            onValueChange = { text ->
                typed = text.filter(Char::isDigit).take(3)
                typed.toIntOrNull()?.takeIf(AutoBpm::isValidBpm)?.let { if (it != state.effectiveBpm) connection.setBpm(it) }
            },
            singleLine = true,
            label = { Text("BPM") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = StudioColors.Text,
                unfocusedTextColor = StudioColors.Text,
                focusedBorderColor = StudioColors.Violet,
                unfocusedBorderColor = StudioColors.Border,
                focusedLabelColor = StudioColors.VioletLight,
                unfocusedLabelColor = StudioColors.Muted,
                cursorColor = StudioColors.VioletLight,
            ),
            modifier = Modifier.width(96.dp),
        )
    }
    if (state.manualBpm != null) {
        TextButton(onClick = { connection.setBpm(null) }) { Text("Voltar ao ritmo detectado", color = StudioColors.VioletLight, fontSize = 14.sp) }
    }
}

@Composable
private fun BpmButton(label: String, description: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        border = BorderStroke(1.dp, StudioColors.Border),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
        modifier = Modifier.height(48.dp).semantics { contentDescription = description },
    ) { Text(label, color = StudioColors.Text, fontSize = 15.sp) }
}

/** Chip de ambiente: apagado continua tocável, para mostrar o motivo. */
@Composable
private fun AmbienceChip(label: String, on: Boolean, disabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        border = BorderStroke(1.dp, if (on) StudioColors.Violet else StudioColors.Border),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (on) StudioColors.Violet.copy(alpha = 0.18f) else Color.Transparent,
        ),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
        modifier = Modifier.height(48.dp).semantics { if (disabled) stateDescription = "indisponível" else if (on) stateDescription = "ligado" },
    ) {
        Text(
            label,
            color = when {
                on -> StudioColors.VioletLight
                disabled -> StudioColors.Muted.copy(alpha = 0.6f)
                else -> StudioColors.Text
            },
            fontSize = 14.sp,
            maxLines = 1,
        )
    }
}
