package com.slowcore.nativo.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.slowcore.nativo.R
import com.slowcore.studio.bubble.FloatingBubbleService
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect

/**
 * N5.7a: a barra de cima do Player, das Playlists e do Estúdio com o botão "Bolha", como a `MobileTopBar.tsx` do app
 * antigo. A permissão de aparecer sobre outros apps só é pedida aqui, ao ligar, nunca ao abrir o app.
 */
@Composable
fun BubbleBar() {
    val context = LocalContext.current
    var running by remember { mutableStateOf(FloatingBubbleService.isRunning) }
    var asking by rememberSaveable { mutableStateOf(false) }
    // a Bolha também fecha por fora (o X dela, a notificação): o botão confere ao voltar para a tela
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) running = FloatingBubbleService.isRunning
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // ligar e fechar levam um instante: o botão acompanha
    var checks by remember { mutableStateOf(0) }
    LaunchedEffect(checks) {
        if (checks == 0) return@LaunchedEffect
        repeat(8) {
            delay(250)
            running = FloatingBubbleService.isRunning
        }
    }
    val start = {
        if (FloatingBubbleService.start(context)) {
            Toast.makeText(context, BubbleText.STARTED, Toast.LENGTH_LONG).show()
        }
        checks++
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (FloatingBubbleService.canShow(context)) start() else Toast.makeText(context, BubbleText.DENIED, Toast.LENGTH_LONG).show()
    }

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.End,
    ) {
        OutlinedButton(
            onClick = {
                when {
                    running -> { FloatingBubbleService.stop(context); checks++ }
                    FloatingBubbleService.canShow(context) -> start()
                    else -> asking = true
                }
            },
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, if (running) StudioColors.Violet else StudioColors.Border),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = if (running) StudioColors.Violet.copy(alpha = 0.2f) else StudioColors.Card,
                contentColor = StudioColors.Text,
            ),
            contentPadding = PaddingValues(horizontal = 12.dp),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .semantics {
                    contentDescription = if (running) "Desligar Bolha Flutuante" else "Ligar Bolha Flutuante"
                    stateDescription = if (running) "Ligada" else "Desligada"
                },
        ) {
            Box(
                Modifier
                    .size(8.dp)
                    .background(if (running) Color(0xFF34D399) else StudioColors.Muted, CircleShape),
            )
            Spacer(Modifier.width(8.dp))
            Icon(painterResource(R.drawable.ic_layers), contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Bolha", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }

    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            containerColor = StudioColors.Card,
            titleContentColor = StudioColors.Text,
            textContentColor = StudioColors.Muted,
            title = { Text(BubbleText.SETUP_TITLE) },
            text = { Text(BubbleText.setupMessage(context.getString(R.string.app_name))) },
            confirmButton = {
                TextButton(onClick = {
                    asking = false
                    val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                    runCatching { settings.launch(intent) }.onFailure {
                        Toast.makeText(context, BubbleText.DENIED, Toast.LENGTH_LONG).show()
                    }
                }) { Text("Permitir", color = StudioColors.VioletLight) }
            },
            dismissButton = {
                TextButton(onClick = { asking = false }) { Text("Agora não", color = StudioColors.Text) }
            },
        )
    }
}

/** As frases da Bolha no app antigo (`strings.xml`), com o nome deste app. */
internal object BubbleText {
    const val SETUP_TITLE = "Mostrar Bolha Flutuante"
    const val STARTED = "Bolha ligada: toque nela por cima do app de música."
    const val DENIED = "Sem a permissão de exibir sobre outros apps a Bolha não pode aparecer."

    fun setupMessage(appName: String) =
        "A Bolha fica por cima dos outros apps para você trocar o efeito sem sair da música.\n\n" +
            "Na próxima tela, toque em \"$appName\" na lista, ative \"Permitir exibição sobre outros apps\" e volte para cá."
}
