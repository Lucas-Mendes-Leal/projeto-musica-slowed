package com.slowcore.nativo.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.slowcore.nativo.R
import com.slowcore.studio.bubble.BubblePrefs
import com.slowcore.studio.bubble.FloatingBubbleService
import com.slowcore.studio.bubble.NowPlayingReader
import kotlinx.coroutines.delay

/**
 * N5.7a: a barra de cima do Player, das Playlists e do Estúdio com o botão "Bolha", como a `MobileTopBar.tsx` do app
 * antigo. A permissão de aparecer sobre outros apps só é pedida aqui, ao ligar, nunca ao abrir o app.
 *
 * N5.7b: a engrenagem abre o menu do app antigo: Mostrar/Fechar, "Mostrar ao sair com música" e "Opções avançadas".
 */
@Composable
fun BubbleBar(leading: @Composable RowScope.() -> Unit = {}) {
    val context = LocalContext.current
    val prefs = remember { BubblePrefs(context) }
    var running by remember { mutableStateOf(FloatingBubbleService.isRunning) }
    var autoShow by remember { mutableStateOf(prefs.autoShow) }
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf(false) }
    // o pedido de permissão veio da chave "Mostrar ao sair com música" (aí não abre a Bolha agora)
    var askingForAuto by rememberSaveable { mutableStateOf(false) }
    var advanced by rememberSaveable { mutableStateOf(false) }

    // a Bolha também fecha por fora (o X dela, a notificação) e a permissão pode ser tirada nos ajustes do Android
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                running = FloatingBubbleService.isRunning
                if (prefs.autoShow && !FloatingBubbleService.canShow(context)) prefs.autoShow = false
                autoShow = prefs.autoShow
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // ligar e fechar levam um instante: o botão acompanha
    var checks by remember { mutableIntStateOf(0) }
    LaunchedEffect(checks) {
        if (checks == 0) return@LaunchedEffect
        repeat(8) {
            delay(250)
            running = FloatingBubbleService.isRunning
        }
    }
    val start: () -> Unit = {
        if (FloatingBubbleService.start(context)) Toast.makeText(context, BubbleText.STARTED, Toast.LENGTH_LONG).show()
        checks++
    }
    val enableAuto: () -> Unit = {
        prefs.autoShow = true
        autoShow = true
        Toast.makeText(context, BubbleText.AUTO_ENABLED, Toast.LENGTH_LONG).show()
    }
    val toggle: () -> Unit = {
        when {
            running -> { FloatingBubbleService.stop(context); checks++ }
            FloatingBubbleService.canShow(context) -> start()
            else -> { askingForAuto = false; asking = true }
        }
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        when {
            !FloatingBubbleService.canShow(context) -> Toast.makeText(context, BubbleText.DENIED, Toast.LENGTH_LONG).show()
            askingForAuto -> enableAuto()
            else -> start()
        }
        askingForAuto = false
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            leading()
            OutlinedButton(
                onClick = toggle,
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
                Box(Modifier.size(8.dp).background(if (running) Color(0xFF34D399) else StudioColors.Muted, CircleShape))
                Spacer(Modifier.width(8.dp))
                Icon(painterResource(R.drawable.ic_layers), contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Bolha", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.width(6.dp))
            IconButton(
                onClick = { menuOpen = !menuOpen },
                modifier = Modifier
                    .size(48.dp)
                    .semantics {
                        contentDescription = "Opções da Bolha Flutuante"
                        stateDescription = if (menuOpen) "Aberto" else "Fechado"
                    },
            ) {
                Icon(painterResource(R.drawable.ic_settings), contentDescription = null, tint = if (menuOpen) StudioColors.VioletLight else StudioColors.Text, modifier = Modifier.size(20.dp))
            }
        }
        // por cima da tela, como o menu do app antigo: o Player embaixo não muda de tamanho
        if (menuOpen) Popup(
            alignment = Alignment.TopEnd,
            offset = IntOffset(0, with(LocalDensity.current) { 52.dp.roundToPx() }),
            onDismissRequest = { menuOpen = false },
            properties = PopupProperties(focusable = true),
        ) {
            val shape = RoundedCornerShape(12.dp)
            Column(
                Modifier
                    .padding(horizontal = 16.dp)
                    .widthIn(max = 420.dp)
                    .fillMaxWidth()
                    .background(StudioColors.Card, shape)
                    .border(1.dp, StudioColors.Border, shape)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Bolha Flutuante: " + if (running) "Ligada" else "Desligada",
                        color = if (running) Color(0xFF6EE7B7) else StudioColors.Muted,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    SmallButton(if (running) "Fechar Bolha" else "Mostrar Bolha") { toggle(); menuOpen = false }
                }
                SwitchRow("Mostrar ao sair com música", "Aparece fora do app e some ao voltar.", autoShow) { on ->
                    when {
                        !on -> { prefs.autoShow = false; autoShow = false }
                        FloatingBubbleService.canShow(context) -> enableAuto()
                        else -> { askingForAuto = true; asking = true }
                    }
                }
                SmallButton("Opções avançadas", icon = R.drawable.ic_settings) { menuOpen = false; advanced = true }
            }
        }
    }

    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false; askingForAuto = false },
            containerColor = StudioColors.Card,
            titleContentColor = StudioColors.Text,
            textContentColor = StudioColors.Muted,
            title = { Text(BubbleText.SETUP_TITLE) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(BubbleText.setupMessage(context.getString(R.string.app_name)))
                    // como no app antigo: dá para ver as opções sem liberar nada
                    TextButton(onClick = { asking = false; askingForAuto = false; advanced = true }) {
                        Text("Opções avançadas", color = StudioColors.VioletLight)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    asking = false
                    val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                    runCatching { settings.launch(intent) }.onFailure {
                        askingForAuto = false
                        Toast.makeText(context, BubbleText.DENIED, Toast.LENGTH_LONG).show()
                    }
                }) { Text("Permitir", color = StudioColors.VioletLight) }
            },
            dismissButton = {
                TextButton(onClick = { asking = false; askingForAuto = false }) { Text("Agora não", color = StudioColors.Text) }
            },
        )
    }
    if (advanced) AdvancedDialog(prefs, onClose = { advanced = false })
}

/** "Opções avançadas da Bolha" do app antigo: a mistura no celular todo, a detecção extra pelo PC e o nome da música. */
@Composable
private fun AdvancedDialog(prefs: BubblePrefs, onClose: () -> Unit) {
    val context = LocalContext.current
    var globalMix by remember { mutableStateOf(prefs.globalMixFallback) }
    var mediaAccess by remember { mutableStateOf(NowPlayingReader.hasAccess(context)) }
    val dumpGranted = remember { ContextCompat.checkSelfPermission(context, Manifest.permission.DUMP) == PackageManager.PERMISSION_GRANTED }
    val command = "adb shell pm grant ${context.packageName} android.permission.DUMP"
    // voltando dos ajustes do Android, a liberação do nome da música já aparece
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) mediaAccess = NowPlayingReader.hasAccess(context)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val save = {
        prefs.globalMixFallback = globalMix
        FloatingBubbleService.refreshOptions(context)
    }
    AlertDialog(
        onDismissRequest = { save(); onClose() },
        containerColor = StudioColors.Card,
        titleContentColor = StudioColors.Text,
        textContentColor = StudioColors.Muted,
        title = { Text("Opções avançadas da Bolha") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .toggleable(value = globalMix, role = Role.Checkbox) { globalMix = it },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = globalMix,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(checkedColor = StudioColors.Violet, uncheckedColor = StudioColors.Muted),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("Aplicar em todo o celular se o app não for reconhecido", color = StudioColors.Text, fontSize = 14.sp)
                }
                Text(if (dumpGranted) BubbleText.DUMP_ON else BubbleText.DUMP_OFF, fontSize = 14.sp)
                if (!dumpGranted) {
                    SelectionContainer { Text(command, color = StudioColors.Text, fontSize = 12.sp, fontFamily = FontFamily.Monospace) }
                    SmallButton("Copiar comando") {
                        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("SlowCore ADB", command))
                        Toast.makeText(context, "Comando copiado.", Toast.LENGTH_SHORT).show()
                    }
                }
                Text(if (mediaAccess) BubbleText.MEDIA_ON else BubbleText.MEDIA_OFF, fontSize = 14.sp)
                if (!mediaAccess) SmallButton("Permitir ver a música") { openMediaAccessSettings(context) }
            }
        },
        confirmButton = {
            TextButton(onClick = { save(); onClose() }) { Text("Pronto", color = StudioColors.VioletLight) }
        },
    )
}

/** A tela do Android onde a pessoa deixa a Bolha ver qual música toca em outro app (opcional). */
private fun openMediaAccessSettings(context: Context) {
    val component = NowPlayingReader.listenerComponent(context)
    val detail = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString())
    } else {
        null
    }
    val opened = listOfNotNull(detail, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)).any { runCatching { context.startActivity(it) }.isSuccess }
    if (!opened) Toast.makeText(context, BubbleText.MEDIA_OFF, Toast.LENGTH_LONG).show()
}

/** As frases da Bolha no app antigo (`strings.xml`), com o nome deste app. */
internal object BubbleText {
    const val SETUP_TITLE = "Mostrar Bolha Flutuante"
    const val STARTED = "Bolha ligada: toque nela por cima do app de música."
    const val DENIED = "Sem a permissão de exibir sobre outros apps a Bolha não pode aparecer."
    const val AUTO_ENABLED = "Bolha automática ligada: ela vai aparecer ao sair do app com música."
    const val DUMP_ON = "Detecção extra: liberada ✔"
    const val DUMP_OFF = "Detecção extra (opcional): ajuda com apps que a Bolha não reconhece. Precisa ligar o celular no PC uma vez e rodar o comando abaixo."
    const val MEDIA_ON = "Nome da música: liberado ✔ (a Bolha abre a mesma música no SlowCore)"
    const val MEDIA_OFF = "Nome da música (opcional): deixe a Bolha ver qual música está tocando para abrir a mesma faixa no SlowCore com Slowed/Nightcore. O SlowCore não lê nem guarda suas notificações."

    fun setupMessage(appName: String) =
        "A Bolha fica por cima dos outros apps para você trocar o efeito sem sair da música.\n\n" +
            "Na próxima tela, toque em \"$appName\" na lista, ative \"Permitir exibição sobre outros apps\" e volte para cá."
}
