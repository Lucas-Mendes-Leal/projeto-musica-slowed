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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import com.slowcore.nativo.playback.CrossfadeSetting
import com.slowcore.nativo.playback.EffectChoice
import com.slowcore.nativo.playback.PlayerConnection
import com.slowcore.nativo.playback.PlayerUiState
import com.slowcore.nativo.playback.SpeedChoice
import com.slowcore.studio.LoopPoint
import com.slowcore.studio.LoopRange
import com.slowcore.studio.LoopState
import com.slowcore.studio.SleepTimerLogic

@Composable
internal fun SectionDialog(loop: LoopState, connection: PlayerConnection, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Card,
        title = { Text("Repetir trecho", color = StudioColors.Text) },
        text = {
            Column {
                Text(
                    "Marque o início e o fim com a música tocando. O trecho fica repetindo até você desligar.",
                    color = StudioColors.Muted,
                    fontSize = 14.sp,
                )
                Spacer(Modifier.height(12.dp))
                Text(LoopRange.formatSectionSummary(loop), color = StudioColors.Text, fontSize = 16.sp)
                Spacer(Modifier.height(12.dp))
                // um embaixo do outro: lado a lado o texto quebra em 360dp e os botões mudam de lugar
                OutlinedButton(onClick = { connection.markSection(LoopPoint.START) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Marcar início aqui", color = StudioColors.Text, maxLines = 1)
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { connection.markSection(LoopPoint.END) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Marcar fim aqui", color = StudioColors.Text, maxLines = 1)
                }
                if (loop.section != null) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Repetir o trecho", color = StudioColors.Text, modifier = Modifier.weight(1f))
                        Switch(
                            checked = loop.sectionActive,
                            onCheckedChange = { connection.setSectionActive(it) },
                            colors = SwitchDefaults.colors(checkedTrackColor = StudioColors.Violet),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Pronto", color = StudioColors.VioletLight) } },
        dismissButton = {
            if (loop.section != null) {
                TextButton(onClick = { connection.clearSection() }) { Text("Apagar trecho", color = StudioColors.Muted) }
            }
        },
    )
}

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

@Composable
internal fun SleepDialog(active: Boolean, connection: PlayerConnection, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Card,
        title = { Text("Timer para dormir", color = StudioColors.Text) },
        text = {
            Column {
                Text(
                    "A música para sozinha. Nos últimos ${SleepTimerLogic.FADE_DURATION_SECONDS} segundos o volume baixa aos poucos.",
                    color = StudioColors.Muted,
                    fontSize = 14.sp,
                )
                Spacer(Modifier.height(8.dp))
                SleepTimerLogic.PRESET_MINUTES.forEach { minutes ->
                    TextButton(onClick = { connection.sleepMinutes(minutes); onDismiss() }) {
                        Text("Daqui a $minutes minutos", color = StudioColors.Text, fontSize = 16.sp)
                    }
                }
                TextButton(onClick = { connection.sleepEndOfTrack(); onDismiss() }) {
                    Text("No fim desta música", color = StudioColors.Text, fontSize = 16.sp)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar", color = StudioColors.VioletLight) } },
        dismissButton = {
            if (active) TextButton(onClick = { connection.cancelSleep(); onDismiss() }) { Text("Desligar timer", color = StudioColors.Muted) }
        },
    )
}

@Composable
internal fun CrossfadeDialog(setting: CrossfadeSetting, repeatTrack: Boolean, connection: PlayerConnection, onDismiss: () -> Unit) {
    // o arraste muda só o número na tela; o ajuste vai para o tocador ao soltar
    var seconds by remember(setting.seconds) { mutableStateOf(setting.seconds.toFloat()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Card,
        title = { Text("Passagem suave", color = StudioColors.Text) },
        text = {
            Column {
                Text(
                    when {
                        repeatTrack -> "Desligada enquanto Repetir: música estiver ligado."
                        setting.enabled -> "Mistura o fim de uma música com o começo da próxima por ${setting.seconds} s, com proteção de volume."
                        else -> "Passagem direta, sem silêncio entre as músicas."
                    },
                    color = StudioColors.Muted,
                    fontSize = 14.sp,
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Misturar as músicas", color = StudioColors.Text, modifier = Modifier.weight(1f))
                    Switch(
                        checked = setting.enabled,
                        onCheckedChange = { connection.setCrossfade(setting.copy(enabled = it)) },
                        colors = SwitchDefaults.colors(checkedTrackColor = StudioColors.Violet),
                    )
                }
                if (setting.enabled) {
                    Spacer(Modifier.height(12.dp))
                    Text("Duração: ${CrossfadeSetting.clampSeconds(seconds.toDouble())} s", color = StudioColors.Text, fontSize = 16.sp)
                    Slider(
                        value = seconds,
                        onValueChange = { seconds = it },
                        onValueChangeFinished = {
                            connection.setCrossfade(setting.copy(seconds = CrossfadeSetting.clampSeconds(seconds.toDouble())))
                        },
                        valueRange = CrossfadeSetting.MIN_SECONDS.toFloat()..CrossfadeSetting.MAX_SECONDS.toFloat(),
                        steps = CrossfadeSetting.MAX_SECONDS - CrossfadeSetting.MIN_SECONDS - 1,
                        colors = SliderDefaults.colors(
                            thumbColor = StudioColors.VioletLight,
                            activeTrackColor = StudioColors.Violet,
                            inactiveTrackColor = StudioColors.Border,
                        ),
                    )
                    Text(
                        "Não mistura com um trecho repetindo, com o timer no fim da música nem na última da fila.",
                        color = StudioColors.Muted,
                        fontSize = 13.sp,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar", color = StudioColors.VioletLight) } },
    )
}
