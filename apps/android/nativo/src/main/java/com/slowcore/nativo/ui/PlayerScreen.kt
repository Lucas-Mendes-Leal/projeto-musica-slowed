package com.slowcore.nativo.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.os.SystemClock
import com.slowcore.studio.LoopPoint
import com.slowcore.studio.LoopRange
import com.slowcore.studio.SleepTimerLogic
import com.slowcore.studio.SleepTimerMode
import com.slowcore.nativo.R
import com.slowcore.nativo.playback.PlayerConnection
import com.slowcore.nativo.playback.PlayerFormat
import com.slowcore.nativo.playback.PlayerUiState
import com.slowcore.core.presets.AutoBpm
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.slowcore.nativo.export.Exports
import com.slowcore.nativo.playback.CrossfadeSetting
import com.slowcore.nativo.playback.EffectChoice
import com.slowcore.nativo.playback.SpeedChoice
import com.slowcore.core.presets.PresetCatalog
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription

/**
 * A aba Player com o motor nativo. N4.1a: escolher músicas do celular, tocar, pular e arrastar.
 * N4.1c: repetir a música ou um trecho, timer para dormir e fila (adicionar, subir, descer, tirar).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(connection: PlayerConnection) {
    val state = connection.state
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        connection.playUris(uris)
    }
    val pick = { picker.launch(arrayOf("audio/*")) }
    val adder = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        connection.addUris(uris)
    }
    val add = { adder.launch(arrayOf("audio/*")) }
    var dialog by remember { mutableStateOf<PlayerDialog?>(null) }
    var now by remember { mutableStateOf(SystemClock.elapsedRealtime()) }

    // a posição (e o tempo do timer) andam sozinhos, mas só com a tela à vista (N4.9)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, state.isPlaying, state.sleepMode) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (state.isPlaying || state.sleepMode == SleepTimerMode.DURATION) {
                connection.refreshPosition()
                now = SystemClock.elapsedRealtime()
                delay(250)
            }
        }
    }

    if (!state.hasQueue) {
        EmptyPlayer(onPick = pick)
        return
    }

    var dragging by remember { mutableStateOf<Float?>(null) }
    val duration = state.durationMs.coerceAtLeast(1)
    val fraction = dragging ?: (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Text("Tocando agora · ${state.queueLabel}", color = StudioColors.Muted, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        Text(
            text = state.title.ifEmpty { "Carregando…" },
            color = StudioColors.Text,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        Text(state.rhythmLabel, color = StudioColors.Muted, fontSize = 13.sp)
        Spacer(Modifier.height(16.dp))
        Slider(
            value = fraction,
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { connection.seekTo((it * duration).toLong()) }
                dragging = null
            },
            colors = SliderDefaults.colors(
                thumbColor = StudioColors.VioletLight,
                activeTrackColor = StudioColors.Violet,
                inactiveTrackColor = StudioColors.Border,
            ),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(PlayerFormat.time((fraction * duration).toLong()), color = StudioColors.Muted, fontSize = 13.sp)
            Text(PlayerFormat.time(state.durationMs), color = StudioColors.Muted, fontSize = 13.sp)
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { connection.previous() }, modifier = Modifier.size(56.dp)) {
                Icon(painterResource(R.drawable.ic_skip_previous), "Anterior", tint = StudioColors.Text, modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.width(20.dp))
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .background(StudioColors.Violet, CircleShape)
                    .clickable { connection.togglePlay() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                    contentDescription = if (state.isPlaying) "Pausar" else "Tocar",
                    tint = StudioColors.Text,
                    modifier = Modifier.size(36.dp),
                )
            }
            Spacer(Modifier.width(20.dp))
            IconButton(onClick = { connection.next() }, modifier = Modifier.size(56.dp)) {
                Icon(painterResource(R.drawable.ic_skip_next), "Próxima", tint = StudioColors.Text, modifier = Modifier.size(32.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChipButton(
                icon = if (state.repeatTrack) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
                label = state.repeatLabel,
                on = state.repeatTrack,
                onClick = { connection.toggleRepeatTrack() },
            )
            ChipButton(R.drawable.ic_section, state.sectionLabel, on = state.loop.sectionActive) { dialog = PlayerDialog.Section }
            ChipButton(R.drawable.ic_bedtime, state.sleepLabel(now), on = state.sleepMode != SleepTimerMode.OFF) { dialog = PlayerDialog.Sleep }
            ChipButton(R.drawable.ic_speed, state.speedLabel, on = state.speedPresetId != SpeedChoice.NORMAL || state.ambienceIds.isNotEmpty()) { dialog = PlayerDialog.Speed }
            // N4.7b: deixa todas as músicas no mesmo volume, sem estourar (como no app antigo)
            ChipButton(R.drawable.ic_volume, state.sameVolumeLabel, on = state.sameVolume) { connection.setSameVolume(!state.sameVolume) }
            // N4.7c3: mistura o fim de uma música com o começo da próxima
            ChipButton(R.drawable.ic_crossfade, state.crossfade.label, on = state.crossfade.enabled) { dialog = PlayerDialog.Crossfade }
            // N4.10c: a música com o efeito num arquivo
            ChipButton(R.drawable.ic_export, exportLabel(Exports.status), on = Exports.running) { dialog = PlayerDialog.Export }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = add, border = BorderStroke(1.dp, StudioColors.Border), modifier = Modifier.weight(1f)) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null, tint = StudioColors.VioletLight)
                Spacer(Modifier.width(6.dp))
                Text("Adicionar", color = StudioColors.Text, maxLines = 1)
            }
            OutlinedButton(onClick = pick, border = BorderStroke(1.dp, StudioColors.Border), modifier = Modifier.weight(1f)) {
                Text("Trocar a fila", color = StudioColors.Text, maxLines = 1)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("Fila", color = StudioColors.Muted, fontSize = 13.sp)
        Spacer(Modifier.height(4.dp))
        LazyColumn(Modifier.fillMaxWidth()) {
            itemsIndexed(state.queueTitles) { i, title ->
                QueueRow(
                    title = title,
                    current = i == state.index,
                    canMoveUp = i > 0,
                    canMoveDown = i < state.queueTitles.lastIndex,
                    onPlay = { connection.jumpTo(i) },
                    onMoveUp = { connection.move(i, i - 1) },
                    onMoveDown = { connection.move(i, i + 1) },
                    onRemove = { connection.removeAt(i) },
                )
            }
        }
    }

    when (dialog) {
        PlayerDialog.Section -> SectionDialog(state.loop, connection) { dialog = null }
        PlayerDialog.Sleep -> SleepDialog(state.sleepMode != SleepTimerMode.OFF, connection) { dialog = null }
        PlayerDialog.Speed -> EffectDialog(state, connection) { dialog = null }
        PlayerDialog.Crossfade -> CrossfadeDialog(state.crossfade, state.repeatTrack, connection) { dialog = null }
        PlayerDialog.Export -> ExportDialog(state, connection) { dialog = null }
        null -> Unit
    }
}

private enum class PlayerDialog { Section, Sleep, Speed, Crossfade, Export }

@Composable
private fun ChipButton(icon: Int, label: String, on: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        border = BorderStroke(1.dp, if (on) StudioColors.Violet else StudioColors.Border),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (on) StudioColors.Violet.copy(alpha = 0.18f) else androidx.compose.ui.graphics.Color.Transparent,
        ),
        modifier = Modifier.height(44.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = if (on) StudioColors.VioletLight else StudioColors.Muted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = StudioColors.Text, fontSize = 14.sp, maxLines = 1)
    }
}

@Composable
private fun QueueRow(
    title: String,
    current: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onPlay: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            color = if (current) StudioColors.VioletLight else StudioColors.Text,
            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onPlay)
                .padding(vertical = 12.dp),
        )
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "Opções de $title", tint = StudioColors.Muted)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Tocar agora") }, onClick = { menu = false; onPlay() })
                if (canMoveUp) DropdownMenuItem(text = { Text("Subir na fila") }, onClick = { menu = false; onMoveUp() })
                if (canMoveDown) DropdownMenuItem(text = { Text("Descer na fila") }, onClick = { menu = false; onMoveDown() })
                DropdownMenuItem(text = { Text("Tirar da fila") }, onClick = { menu = false; onRemove() })
            }
        }
    }
}

@Composable
private fun SectionDialog(loop: com.slowcore.studio.LoopState, connection: PlayerConnection, onDismiss: () -> Unit) {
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
private fun EffectDialog(state: PlayerUiState, connection: PlayerConnection, onDismiss: () -> Unit) {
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
            containerColor = if (on) StudioColors.Violet.copy(alpha = 0.18f) else androidx.compose.ui.graphics.Color.Transparent,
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
private fun SleepDialog(active: Boolean, connection: PlayerConnection, onDismiss: () -> Unit) {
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
private fun CrossfadeDialog(setting: CrossfadeSetting, repeatTrack: Boolean, connection: PlayerConnection, onDismiss: () -> Unit) {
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

@Composable
private fun EmptyPlayer(onPick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .background(StudioColors.Violet.copy(alpha = 0.18f), RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_tab_player), null, tint = StudioColors.VioletLight, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(AppTab.Player.emptyTitle, color = StudioColors.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(AppTab.Player.emptyText, color = StudioColors.Muted, fontSize = 15.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onPick,
            colors = ButtonDefaults.buttonColors(containerColor = StudioColors.Violet, contentColor = StudioColors.Text),
            modifier = Modifier.height(48.dp),
        ) {
            Icon(painterResource(R.drawable.ic_add), contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Escolher músicas", fontSize = 16.sp)
        }
    }
}
