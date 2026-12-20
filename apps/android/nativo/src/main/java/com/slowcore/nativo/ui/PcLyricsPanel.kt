package com.slowcore.nativo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.slowcore.nativo.R
import com.slowcore.nativo.lyrics.LyricsSong
import com.slowcore.nativo.lyrics.PcLyrics

/** N5.4d: gerar a letra com a IA do Estúdio no PC, ou marcar o tempo de [plain] (`PcAiLyricsRow.tsx`). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PcLyricsPanel(pc: PcLyrics, song: LyricsSong, plain: String?) {
    val state = pc.state
    val here = state.about == song.key
    Panel {
        Hint(if (plain != null) "A IA do Estúdio no PC marca o tempo de cada linha." else "A IA do Estúdio no PC escuta a música e escreve a letra.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton(if (plain != null) "Sincronizar com IA no PC" else "Gerar com IA no PC", icon = R.drawable.ic_computer, enabled = !state.busy) { pc.start(song, plain) }
            if (state.host != null) SmallButton("Esquecer o PC", enabled = !state.busy, spoken = "Esquecer o PC ${state.host}", onClick = pc::forget)
        }
        when {
            here && state.message != null -> Status(state.message, state.busy)
            state.busy -> Status("O PC está fazendo a letra de outra música.", running = true)
        }
        if (state.askingCode && state.host == null) PairForm(pc, song, plain)
        if (state.host != null) Hint("A música vai só para o seu PC (${state.host}), pela rede de casa.")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PairForm(pc: PcLyrics, song: LyricsSong, plain: String?) {
    var code by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val pair = {
        focus.clearFocus()
        pc.pair(song, code, address, plain)
    }
    Text("No PC, abra o Estúdio com a ponte do celular ligada (no mesmo Wi-Fi) e digite o código que aparece lá.", color = StudioColors.Text, fontSize = 15.sp)
    Field(code, "Código (6 números)", Modifier.fillMaxWidth(), KeyboardType.Number, onDone = pair) { text -> code = text.filter { it in '0'..'9' }.take(6) }
    Field(address, "Endereço do PC (opcional)", Modifier.fillMaxWidth(), KeyboardType.Uri, onDone = pair) { address = it.take(40) }
    SmallButton("Parear", on = true, enabled = !pc.state.busy, spoken = "Parear com o PC", onClick = pair)
}

/** A janela rola até o aviso: quem tocou no último botão não via o que aconteceu. */
@Composable
private fun Status(text: String, running: Boolean) {
    val place = remember { BringIntoViewRequester() }
    LaunchedEffect(text) { place.bringIntoView() }
    Row(
        Modifier
            .bringIntoViewRequester(place)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (running) CircularProgressIndicator(Modifier.size(20.dp), color = StudioColors.VioletLight, strokeWidth = 2.dp)
        Text(text, color = StudioColors.Text, fontSize = 15.sp)
    }
}
