package com.slowcore.nativo.ui

import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.slowcore.nativo.R
import com.slowcore.nativo.playback.PlayerConnection
import com.slowcore.nativo.playback.PlayerFormat
import com.slowcore.nativo.playback.PlayerUiState
import com.slowcore.studio.SleepTimerMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * A aba Player (N5.1a), com o visual do app antigo (`MobilePlayerView.tsx`): capa, título, botão do efeito,
 * posição, os 5 controles e a barra Fila / Mais. Com o celular deitado, a capa fica de um lado e o resto do outro.
 */
@Composable
fun PlayerScreen(connection: PlayerConnection) {
    val state = connection.state
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        connection.playUris(uris)
    }
    val adder = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        connection.addUris(uris)
    }
    var sheet by rememberSaveable { mutableStateOf<PlayerSheet?>(null) }
    var dialog by rememberSaveable { mutableStateOf<PlayerDialog?>(null) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }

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
        EmptyPlayer(onPick = { picker.launch(AUDIO_TYPES) })
        return
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(0f to StudioColors.Violet.copy(alpha = 0.2f), 0.5f to StudioColors.Bg)),
        contentAlignment = Alignment.TopCenter,
    ) {
        val sideBySide = maxWidth > maxHeight && maxHeight < 480.dp
        if (sideBySide) {
            val side = (maxHeight - 32.dp).coerceIn(96.dp, maxWidth * 0.36f)
            Row(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Cover(state.coverUri, side)
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) { PlayerControls(state, connection, compact = true, onEffect = { dialog = PlayerDialog.Speed }, onSheet = { sheet = it }) }
            }
        } else {
            // a capa cresce com a tela; com a letra do sistema grande, a tela rola
            val side = minOf(maxHeight - 426.dp, maxWidth - 48.dp).coerceIn(160.dp, 280.dp)
            Column(
                Modifier
                    .widthIn(max = 480.dp)
                    .heightIn(min = maxHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Cover(state.coverUri, side)
                PlayerControls(state, connection, compact = false, onEffect = { dialog = PlayerDialog.Speed }, onSheet = { sheet = it })
            }
        }
    }

    when (sheet) {
        PlayerSheet.Queue -> QueueSheet(
            state,
            connection,
            onAdd = { adder.launch(AUDIO_TYPES) },
            onReplace = { picker.launch(AUDIO_TYPES) },
            onDismiss = { sheet = null },
        )
        PlayerSheet.More -> MoreSheet(state, connection, now, onOpen = { dialog = it }, onDismiss = { sheet = null })
        null -> Unit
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

internal enum class PlayerDialog { Section, Sleep, Speed, Crossfade, Export }

internal enum class PlayerSheet { Queue, More }

private val AUDIO_TYPES = arrayOf("audio/*")

/** A capa do arquivo da música (N5.1b) ou, sem ela, o degradê com a nota. */
@Composable
private fun Cover(uri: String?, side: Dp) {
    // na troca de música a capa de antes fica até a nova abrir, sem piscar o degradê
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uri) {
        val path = uri?.toUri()?.path
        image = if (path == null) null else withContext(Dispatchers.IO) { BitmapFactory.decodeFile(path)?.asImageBitmap() }
    }
    val shape = RoundedCornerShape(24.dp)
    Box(
        Modifier
            .size(side)
            .clip(shape)
            .background(Brush.linearGradient(listOf(CoverStart, StudioColors.Violet.copy(alpha = 0.8f), StudioColors.Cyan.copy(alpha = 0.7f))), shape)
            .border(1.dp, Color.White.copy(alpha = 0.1f), shape),
        contentAlignment = Alignment.Center,
    ) {
        val cover = image
        if (cover != null) {
            Image(cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(painterResource(R.drawable.ic_music_note), contentDescription = null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(side / 3))
        }
    }
}

private val CoverStart = Color(0xFF4C1D95)

/**
 * Do título à barra Fila / Mais. [compact] = celular deitado, onde só cabem uns 230 dp de altura: título e
 * artista numa linha, os tempos ao lado da barra de posição e o efeito na mesma linha de Fila e Mais.
 */
@Composable
private fun PlayerControls(
    state: PlayerUiState,
    connection: PlayerConnection,
    compact: Boolean,
    onEffect: () -> Unit,
    onSheet: (PlayerSheet) -> Unit,
) {
    val title = state.title.ifEmpty { "Carregando…" }
    Text(
        text = buildAnnotatedString {
            append(title)
            if (compact && state.artist != null) {
                withStyle(SpanStyle(color = StudioColors.Muted, fontSize = 16.sp, fontWeight = FontWeight.Normal)) { append("  ${state.artist}") }
            }
        },
        color = StudioColors.Text,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        maxLines = if (compact) 1 else 2,
        overflow = TextOverflow.Ellipsis,
    )
    if (!compact && state.artist != null) {
        Text(state.artist, color = StudioColors.Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (!compact) EffectButton(state.effectLabel, onClick = onEffect)
    PositionBar(state.positionMs, state.durationMs, compact, onSeek = { connection.seekTo(it) })
    TransportControls(state, connection, playSize = if (compact) 64.dp else 72.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (compact) EffectButton(state.effectLabel, Modifier.weight(1.5f), onEffect)
        BarButton(R.drawable.ic_tab_playlists, state.queueButtonLabel, Modifier.weight(1f)) { onSheet(PlayerSheet.Queue) }
        // a bolinha avisa que há algo ligado lá dentro; o leitor de tela fala o quê
        BarButton(
            R.drawable.ic_more_horiz,
            "Mais",
            Modifier.weight(1f),
            dot = if (state.loop.sectionActive) StudioColors.Amber else StudioColors.Cyan,
            active = state.moreActive,
        ) { onSheet(PlayerSheet.More) }
    }
}

@Composable
private fun EffectButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        border = BorderStroke(1.dp, StudioColors.Violet.copy(alpha = 0.45f)),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = StudioColors.Violet.copy(alpha = 0.15f)),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .semantics { contentDescription = "Trocar o efeito. Agora: $label" },
    ) {
        Text(
            label,
            color = StudioColors.Text,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(Modifier.width(8.dp))
        Icon(painterResource(R.drawable.ic_tab_studio), contentDescription = null, tint = StudioColors.VioletLight, modifier = Modifier.size(18.dp))
    }
}

/** A posição na música; a onda entra no lugar desta barra na N5.1c. */
@Composable
private fun PositionBar(positionMs: Long, durationMs: Long, compact: Boolean, onSeek: (Long) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val duration = durationMs.coerceAtLeast(1)
    val fraction = dragging ?: (positionMs.toFloat() / duration).coerceIn(0f, 1f)
    val shown = PlayerFormat.time((fraction * duration).toLong())
    val total = PlayerFormat.time(durationMs)
    val slider: @Composable (Modifier) -> Unit = { modifier ->
        Slider(
            value = fraction,
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { onSeek((it * duration).toLong()) }
                dragging = null
            },
            colors = SliderDefaults.colors(
                thumbColor = StudioColors.VioletLight,
                activeTrackColor = StudioColors.Violet,
                inactiveTrackColor = StudioColors.Border,
            ),
            modifier = modifier.semantics {
                contentDescription = "Posição da música"
                stateDescription = "$shown de $total"
            },
        )
    }
    if (compact) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(shown, color = StudioColors.Muted, fontSize = 13.sp)
            slider(Modifier.weight(1f))
            Text(total, color = StudioColors.Muted, fontSize = 13.sp)
        }
    } else {
        Column {
            slider(Modifier)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(shown, color = StudioColors.Muted, fontSize = 13.sp)
                Text(total, color = StudioColors.Muted, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun TransportControls(state: PlayerUiState, connection: PlayerConnection, playSize: Dp) {
    Row(
        Modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToggleControl(R.drawable.ic_shuffle, "Aleatório", state.shuffled, StudioColors.VioletLight, enabled = state.canShuffle) { connection.setShuffle(it) }
        IconButton(onClick = { connection.previous() }, modifier = Modifier.size(56.dp)) {
            Icon(painterResource(R.drawable.ic_skip_previous), "Anterior", tint = StudioColors.Text, modifier = Modifier.size(32.dp))
        }
        IconButton(
            onClick = { connection.togglePlay() },
            colors = IconButtonDefaults.iconButtonColors(containerColor = StudioColors.Violet, contentColor = Color.White),
            modifier = Modifier.size(playSize),
        ) {
            Icon(
                painterResource(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                contentDescription = if (state.isPlaying) "Pausar" else "Tocar",
                modifier = Modifier.size(36.dp),
            )
        }
        IconButton(
            onClick = { connection.next() },
            enabled = state.hasNext,
            colors = IconButtonDefaults.iconButtonColors(
                contentColor = StudioColors.Text,
                disabledContentColor = StudioColors.Text.copy(alpha = 0.3f),
            ),
            modifier = Modifier.size(56.dp),
        ) {
            Icon(painterResource(R.drawable.ic_skip_next), "Próxima", modifier = Modifier.size(32.dp))
        }
        ToggleControl(R.drawable.ic_repeat_one, "Repetir música", state.repeatTrack, StudioColors.Amber) { connection.toggleRepeatTrack() }
    }
}

/** Aleatório e repetir: ligado ganha cor e um fundo redondo; o leitor de tela diz "ligado" ou "desligado". */
@Composable
private fun ToggleControl(icon: Int, label: String, on: Boolean, color: Color, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(if (on) color.copy(alpha = 0.2f) else Color.Transparent)
            .toggleable(value = on, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        val tint = if (on) color else StudioColors.Muted
        Icon(painterResource(icon), contentDescription = null, tint = if (enabled) tint else tint.copy(alpha = 0.3f), modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun BarButton(icon: Int, label: String, modifier: Modifier, dot: Color = Color.Transparent, active: String? = null, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        border = BorderStroke(1.dp, StudioColors.Border),
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.outlinedButtonColors(containerColor = StudioColors.Card),
        contentPadding = PaddingValues(horizontal = 8.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .semantics { if (active != null) stateDescription = active },
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = StudioColors.VioletLight, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = StudioColors.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (active != null) {
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .size(8.dp)
                    .background(dot, CircleShape),
            )
        }
    }
}

@Composable
private fun EmptyPlayer(onPick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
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
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Icon(painterResource(R.drawable.ic_add), contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Escolher do celular", fontSize = 16.sp)
        }
    }
}
