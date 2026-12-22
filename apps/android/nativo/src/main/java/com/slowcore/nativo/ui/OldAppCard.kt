package com.slowcore.nativo.ui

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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import com.slowcore.nativo.library.OldAppLibrary
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** N6.1a: quanto o app antigo tem e quanto já está aqui. Some se o app antigo não está no celular. */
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
    LaunchedEffect(refresh) {
        status = withContext(Dispatchers.IO) { OldAppLibrary.status(context) }
    }
    val shown = status ?: return
    if (shown is OldAppLibrary.Status.Missing) return
    Panel {
        Text("Trazer do app antigo", color = StudioColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
        when (shown) {
            is OldAppLibrary.Status.NoBridge -> Hint(shown.reason)
            is OldAppLibrary.Status.Ready -> {
                val s = shown.summary
                Hint(oldAppText(s.tracks, s.bytes, s.alreadyHere, s.toCopy, s.bytesToCopy))
            }
            OldAppLibrary.Status.Missing -> Unit
        }
    }
}

internal fun oldAppText(tracks: Int, bytes: Long, alreadyHere: Int, toCopy: Int, bytesToCopy: Long): String {
    if (tracks == 0) return "O app antigo não tem músicas guardadas."
    val head = "${count(tracks, "música", "músicas")} no app antigo (${megas(bytes)})"
    return when {
        toCopy == 0 -> "$head. Todas já estão aqui."
        alreadyHere == 0 -> "$head. Nenhuma está aqui ainda."
        else -> "$head. ${count(alreadyHere, "já está", "já estão")} aqui; ${count(toCopy, "falta", "faltam")} (${megas(bytesToCopy)})."
    }
}

private fun count(n: Int, one: String, many: String) = if (n == 1) "1 $one" else "$n $many"

private fun megas(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb < 10) String.format(Locale.forLanguageTag("pt-BR"), "%.1f MB", mb) else "${mb.toLong()} MB"
}
