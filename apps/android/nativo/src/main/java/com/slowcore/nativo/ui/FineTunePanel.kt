package com.slowcore.nativo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.core.presets.AudioSettings
import com.slowcore.nativo.R
import com.slowcore.nativo.playback.EffectChoice
import com.slowcore.nativo.playback.PlayerConnection
import com.slowcore.nativo.playback.PlayerUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull

/** O motor desliza cada mudança em uns 60 ms; mais rápido que isso, uma atropela a outra. */
private const val SEND_EVERY_MS = 60L

/** Quanto esperar o tocador responder antes de mostrar de novo o que ele diz. */
private const val ANSWER_MS = 800L

/**
 * N5.3b: os controles do ajuste fino, como em `ManualControls.tsx`. Mexer em qualquer um muda o som na hora, cria o
 * "Personalizado" e desliga o Automático. "Tom acompanha a velocidade" não veio: com as músicas do aparelho ele
 * sempre acompanha (no app antigo, a chave só vale nos sites).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FineTunePanel(state: PlayerUiState, connection: PlayerConnection, onSave: (() -> Unit)?) {
    // enquanto o dedo anda, a tela mostra o valor dele; o do tocador chega um pouco depois
    var moving by remember { mutableStateOf<AudioSettings?>(null) }
    val shown = moving ?: state.settings
    val send = { s: AudioSettings -> connection.setEffect(connection.state.effect.withCustom(s)) }
    LaunchedEffect(Unit) {
        snapshotFlow { moving }.filterNotNull().collect {
            send(it)
            delay(SEND_EVERY_MS)
        }
    }
    LaunchedEffect(moving) {
        if (moving == null) return@LaunchedEffect
        delay(ANSWER_MS)
        moving = null
    }
    val change = { s: AudioSettings -> moving = s }
    val knob: @Composable (Knob, Boolean) -> Unit = { knob, enabled ->
        KnobRow(knob, shown, enabled, onChange = { change(knob.set(shown, it)) }, onDone = { moving?.let(send) })
    }

    // enquanto um salvo é alterado ([onSave] null), quem explica e guarda é o quadro de cima
    if (onSave != null) {
        Hint(
            if (state.isCustom) "Personalizado: vale para todas as músicas, até você escolher um preset."
            else "Mexer em um controle cria o seu Personalizado" + if (state.auto) " e desliga o Automático." else ".",
        )
        if (state.isCustom) {
            SmallButton("Salvar como preset", icon = R.drawable.ic_add, spoken = "Salvar este ajuste como um preset seu", enabled = moving == null, onClick = onSave)
        }
    }
    Panel {
        knob(Knob.Speed, true)
        Hint("Mais devagar deixa a voz mais grave; mais rápido, mais fina.")
    }
    Panel {
        GroupTitle("Eco")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FineTune.rooms.forEach { room ->
                val label = FineTune.roomLabel(room)
                SmallButton(label, on = shown.reverbRoom == room, spoken = "Eco: $label") { change(FineTune.withRoom(shown, room)) }
            }
        }
        knob(Knob.Echo, shown.reverbRoom != "none")
    }
    Panel {
        GroupTitle("Graves e agudos")
        knob(Knob.Bass, true)
        knob(Knob.Mid, true)
        knob(Knob.Treble, true)
    }
    Panel {
        GroupTitle("Filtros e textura")
        knob(Knob.LowPass, true)
        knob(Knob.HighPass, true)
        knob(Knob.Warmth, true)
    }
    Panel {
        SwitchRow("Rotação 8D suave", "O som passeia de um lado para o outro (use fones).", shown.pan8dEnabled) { change(shown.copy(pan8dEnabled = it)) }
        if (shown.pan8dEnabled) knob(Knob.Spin, true)
    }
    SmallButton("Restaurar padrão", spoken = "Restaurar padrão: voltar ao som original", enabled = moving != null || !state.effect.isOriginal) {
        moving = null
        connection.setEffect(EffectChoice())
    }
}

@Composable
private fun ColumnScope.GroupTitle(text: String) = Text(text, color = StudioColors.Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)

@Composable
private fun KnobRow(knob: Knob, settings: AudioSettings, enabled: Boolean, onChange: (Double) -> Unit, onDone: () -> Unit) {
    val text = knob.text(settings)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                knob.label,
                color = if (enabled) StudioColors.Text else StudioColors.Muted,
                fontSize = 15.sp,
                modifier = Modifier.weight(1f),
            )
            Text(text, color = if (enabled) StudioColors.VioletLight else StudioColors.Muted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = knob.read(settings).toFloat(),
            onValueChange = { onChange(it.toDouble()) },
            onValueChangeFinished = onDone,
            valueRange = knob.min.toFloat()..knob.max.toFloat(),
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = StudioColors.VioletLight,
                activeTrackColor = StudioColors.Violet,
                inactiveTrackColor = StudioColors.Border,
                disabledThumbColor = StudioColors.Border,
                disabledActiveTrackColor = StudioColors.Border,
                disabledInactiveTrackColor = StudioColors.Border,
            ),
            modifier = Modifier.semantics {
                contentDescription = knob.label
                stateDescription = text
            },
        )
    }
}
