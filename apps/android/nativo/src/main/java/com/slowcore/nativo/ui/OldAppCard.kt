package com.slowcore.nativo.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.slowcore.nativo.R
import com.slowcore.nativo.library.OldAppImport
import com.slowcore.nativo.library.OldAppLibrary
import com.slowcore.nativo.library.OldAppText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** N6.1: quanto o app antigo tem, quanto já está aqui e o botão que traz o resto. Some se o app antigo não está no celular. */
@Composable
internal fun OldAppCard() {
    val context = LocalContext.current
    var status by remember { mutableStateOf<OldAppLibrary.Status?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    // o app antigo pode ser atualizado ou ganhar músicas enquanto este está aberto
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh++ }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val state = OldAppImport.state
    LaunchedEffect(refresh, OldAppImport.busy) {
        if (!OldAppImport.busy) status = withContext(Dispatchers.IO) { OldAppLibrary.status(context) }
    }
    val shown = status
    // durante a cópia o cartão fica, mesmo que a tela tenha acabado de abrir
    if (!OldAppImport.busy && (shown == null || shown is OldAppLibrary.Status.Missing)) return
    Panel {
        Text("Trazer do app antigo", color = StudioColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
        val bar = Modifier.fillMaxWidth()
        when (state) {
            is OldAppImport.State.Copying -> {
                val progress = state.progress
                Hint(OldAppText.progress(progress))
                if (progress != null && progress.totalBytes > 0) {
                    LinearProgressIndicator({ progress.bytes.toFloat() / progress.totalBytes }, bar, color = StudioColors.Violet, trackColor = StudioColors.Border)
                } else {
                    LinearProgressIndicator(bar, color = StudioColors.Violet, trackColor = StudioColors.Border)
                }
                SmallButton("Cancelar", spoken = "Cancelar a cópia") { OldAppImport.cancel() }
                return@Panel
            }
            OldAppImport.State.Merging -> {
                Hint("Juntando playlists, letras e histórico…")
                LinearProgressIndicator(bar, color = StudioColors.Violet, trackColor = StudioColors.Border)
                return@Panel
            }
            is OldAppImport.State.Done, OldAppImport.State.Idle -> Unit
        }
        when (shown) {
            is OldAppLibrary.Status.NoBridge -> Hint(shown.reason)
            is OldAppLibrary.Status.Ready -> {
                Hint(OldAppText.summary(shown.summary))
                Hint("Vêm as músicas, as capas, as playlists, os presets, as letras, as rádios e o histórico. O app antigo não muda.")
                SmallButton(if (shown.summary.toCopy > 0) "Trazer tudo" else "Juntar os dados de novo", on = shown.summary.toCopy > 0, icon = R.drawable.ic_download) {
                    OldAppImport.start(context)
                }
            }
            OldAppLibrary.Status.Missing, null -> Unit
        }
        if (state is OldAppImport.State.Done) {
            Text(
                state.text,
                color = if (state.ok) StudioColors.Emerald else Danger,
                fontSize = 14.sp,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}
