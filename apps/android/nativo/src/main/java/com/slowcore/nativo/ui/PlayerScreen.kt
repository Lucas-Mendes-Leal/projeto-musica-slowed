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
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import com.slowcore.nativo.library.MusicLibrary
import com.slowcore.nativo.lyrics.LyricsLibrary
import com.slowcore.nativo.playback.PlayerConnection
import com.slowcore.nativo.playback.PlayerUiState
import com.slowcore.nativo.ui.backdrop.PlayerBackground
import com.slowcore.nativo.ui.backdrop.PlayerScene
import com.slowcore.nativo.ui.backdrop.SceneOnCover
import com.slowcore.nativo.ui.backdrop.VinylCover
import com.slowcore.nativo.ui.backdrop.sceneCover
import com.slowcore.nativo.ui.backdrop.spot
import com.slowcore.nativo.ui.backdrop.performer.Rehearsals
import com.slowcore.studio.SleepTimerMode
import com.slowcore.studio.playlist.LyricsText
import com.slowcore.studio.playlist.LyricsTiming
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * A aba Player (N5.1a), com o visual do app antigo (`MobilePlayerView.tsx`): capa, título, botão do efeito,
 * posição, os 5 controles, a linha da letra (N5.4a) e a barra Letra / Fila / Mais. Com o celular deitado, a capa fica de um lado e o resto do outro.
 */
@Composable
fun PlayerScreen(connection: PlayerConnection, library: MusicLibrary, scene: PlayerScene?, stage: Boolean, effectOnTop: Boolean, onStage: (Boolean) -> Unit, onOpenPlaylists: () -> Unit, onOpenStudio: () -> Unit, onCovered: (Boolean) -> Unit) {
    val state = connection.state
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        connection.playUris(uris)
    }
    val adder = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        connection.addUris(uris)
    }
    var sheet by rememberSaveable { mutableStateOf<PlayerSheet?>(null) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    // a letra e a fila cobrem a tela: o fundo animado (N7.2) para enquanto isso
    LaunchedEffect(sheet) { onCovered(sheet == PlayerSheet.Lyrics || sheet == PlayerSheet.Queue) }

    val context = LocalContext.current
    val lyricsLibrary = remember { LyricsLibrary.get(context) }
    val lyricsSong = remember(state.currentUri, state.title, state.artist, state.durationMs, library.tracks) {
        LyricsLibrary.songOf(state.currentUri, state.title, state.artist, state.durationMs, library.tracks)
    }
    val lyricsFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> if (uri != null) lyricsLibrary.openFile(uri) }
    // ao girar, a tela recomeça sem música até o tocador responder: a letra já lida continua valendo
    LaunchedEffect(lyricsSong, state.connected) { if (state.connected) lyricsLibrary.open(lyricsSong) }
    // na troca de música, a letra de antes não aparece na nova
    val lyrics = lyricsLibrary.current?.takeIf { it.key == lyricsSong?.key }
    val timing = remember(lyrics, state.durationMs) { lyrics?.record?.let { LyricsTiming(it, lyrics.text, state.durationMs / 1000.0) } }
    // a tela só é refeita quando o verso muda, e não a cada leitura da posição (N7.6)
    val line by remember(lyrics, timing) { derivedStateOf { if (lyrics == null || timing == null) -1 else LyricsText.activeLine(lyrics.text.lines, timing.toLyrics(connection.time.ms / 1000.0)) } }

    // enquanto a letra da próxima é lida, o espaço da linha fica: senão a tela inteira pula a cada troca (N7.4)
    var lyricRoom by remember { mutableStateOf(false) }
    if (lyrics != null) SideEffect { lyricRoom = lyrics.text.synced }
    val withLyric = lyrics?.text?.synced ?: lyricRoom

    // no Mergulho, os versos sobem em bolhas (N7.4)
    // e o Intérprete sabe onde a voz fala depressa (N7.5)
    val rehearsals = Rehearsals.get(context)
    LaunchedEffect(lyrics, timing) { if (lyrics?.text?.synced == true && timing != null) rehearsals.lyrics(state.currentUri, Rehearsals.syllables(lyrics.text.lines, timing::toTrack)) }
    LaunchedEffect(lyrics?.key, line) { scene?.live?.sing(lyrics?.text?.lines?.getOrNull(line)?.text) }

    // a posição (e o tempo do timer) andam sozinhos, mas só com a tela à vista (N4.9)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val untilNextLine by rememberUpdatedState { seconds: Double -> lyrics?.let { timing?.untilNextLine(it.text.lines, seconds) } }
    LaunchedEffect(lifecycle, state.isPlaying, state.sleepMode) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (state.isPlaying || state.sleepMode == SleepTimerMode.DURATION) {
                connection.refreshPosition()
                now = SystemClock.elapsedRealtime()
                // a linha da letra troca na hora dela, sem esperar a próxima volta (N5.4e)
                val next = if (state.isPlaying) untilNextLine(connection.time.ms / 1000.0) else null
                delay(if (next == null) 250 else (next * 1000 / connection.playbackSpeed).toLong().coerceIn(20, 250))
            }
        }
    }

    // ainda sem resposta do tocador: não dá para dizer que não há música (N7.1)
    if (!state.connected) return
    if (!state.hasQueue) {
        EmptyMessage(
            icon = AppTab.Player.icon,
            title = AppTab.Player.emptyTitle,
            text = AppTab.Player.emptyText,
            action = "Abrir Playlists",
            actionIcon = AppTab.Playlists.icon,
            onAction = onOpenPlaylists,
        ) {
            Spacer(Modifier.height(12.dp))
            SmallButton("Escolher do celular", icon = R.drawable.ic_folder) { picker.launch(AUDIO_TYPES) }
        }
        return
    }

    val seekToLine = { target: LyricsText.Line -> if (timing != null) connection.seekTo((timing.toTrack(target.timeSeconds) * 1000).roundToLong()) }
    if (stage) {
        val lines = lyrics?.let { if (it.text.synced) it.text.lines else emptyList() }
        ReadableOver(scene) { StageScreen(state, connection, lines, line, seekToLine, onClose = { onStage(false) }) }
        return
    }
    val openStage = { onStage(true) }
    DisposableEffect(scene?.live) { onDispose { scene?.live?.spots?.clear() } }

    BoxWithConstraints(
        Modifier.fillMaxSize(),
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
                Cover(state.coverUri, side, scene)
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) { ReadableOver(scene) { PlayerControls(state, connection, if (withLyric) lyrics?.text?.lines.orEmpty() else null, line, scene, compact = true, effect = !effectOnTop, onEffect = onOpenStudio, onStage = openStage, onSheet = { sheet = it }) } }
            }
        } else if (scene?.scenic == true) {
            ScenicPlayer(state, scene, maxHeight, maxWidth, synced = withLyric) {
                PlayerControls(state, connection, if (withLyric) lyrics?.text?.lines.orEmpty() else null, line, scene, compact = false, effect = !effectOnTop, names = false, onEffect = onOpenStudio, onStage = openStage, onSheet = { sheet = it })
            }
        } else {
            // a capa cresce com a tela; com a letra do sistema grande, a tela rola
            val below = if (withLyric) 576.dp else 468.dp // com a linha da letra
            val side = minOf(maxHeight - below, maxWidth - 48.dp).coerceIn(148.dp, 280.dp)
            // sem folga para a capa, os espaços encolhem para a barra Letra / Fila / Mais aparecer (N7.2c)
            val tight = maxHeight - below < 200.dp
            Column(
                Modifier
                    .widthIn(max = 480.dp)
                    .heightIn(min = maxHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = if (tight) 8.dp else 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (tight) 9.dp else 14.dp),
            ) {
                Cover(state.coverUri, side, scene)
                ReadableOver(scene) { PlayerControls(state, connection, if (withLyric) lyrics?.text?.lines.orEmpty() else null, line, scene, compact = false, effect = !effectOnTop, onEffect = onOpenStudio, onStage = openStage, onSheet = { sheet = it }) }
            }
        }
    }

    when (sheet) {
        PlayerSheet.Lyrics -> LyricsSheet(
            lyrics,
            lyricsLibrary,
            song = lyricsSong,
            active = line,
            onSeekToLine = seekToLine,
            onChange = { if (lyrics != null) lyricsLibrary.save(lyrics.key, it) },
            onDelete = { if (lyrics != null) lyricsLibrary.delete(lyrics.key) },
            onOpenFile = {
                if (lyricsSong != null) {
                    lyricsLibrary.chooseFileFor(lyricsSong)
                    lyricsFile.launch(ANY_FILE)
                }
            },
            onDismiss = { sheet = null },
        )
        PlayerSheet.Queue -> QueueSheet(
            state,
            connection,
            onAdd = { adder.launch(AUDIO_TYPES) },
            onDismiss = { sheet = null },
        )
        PlayerSheet.More -> MoreSheet(
            state,
            connection,
            now,
            track = library.tracks?.firstOrNull { it.uri == state.currentUri },
            favorite = library.isFavorite(state.currentUri),
            onFavorite = {
                library.toggleFavorite(it.id)
                sheet = null
            },
            onVisual = { sheet = PlayerSheet.Visual },
            onReplace = {
                sheet = null
                picker.launch(AUDIO_TYPES)
            },
            onDismiss = { sheet = null },
        )
        PlayerSheet.Visual -> VisualPanel(state, onDismiss = { sheet = null })
        null -> Unit
    }
    // depois da janela da letra, para abrir em cima dela
    lyricsLibrary.letras?.let { LetrasDialog(it, onPicked = lyricsLibrary::useLetras, onClose = lyricsLibrary::closeLetras) }
}

/**
 * N7.4: o Player com um visual que conta uma história. A capa vira parte da cena (a lua do Mundo da Música, a folha do
 * Desenhista) ou encolhe num canto (Mergulho), e entre ela e os controles fica livre para o desenho.
 */
@Composable
private fun ScenicPlayer(state: PlayerUiState, scene: PlayerScene, high: Dp, wide: Dp, synced: Boolean, controls: @Composable () -> Unit) {
    val look = scene.look.background
    Column(
        Modifier
            .widthIn(max = 480.dp)
            .heightIn(min = high)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        ReadableOver(scene) {
            if (look == PlayerBackground.Dive || look == PlayerBackground.Performer) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(state.coverUri, 52.dp, scene)
                    Column { Names(state, TextAlign.Start) }
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (look == PlayerBackground.World) 4.dp else 0.dp)) {
                    val below = if (synced) 372.dp else 276.dp // os controles
                    val side = if (look == PlayerBackground.World) minOf(wide * 0.36f, high - below - 200.dp).coerceIn(96.dp, 180.dp) else minOf(wide * 0.755f, high - below - 64.dp).coerceIn(180.dp, 360.dp)
                    Cover(state.coverUri, side, scene)
                    Spacer(Modifier.height(if (look == PlayerBackground.Sketch) 14.dp else 4.dp))
                    Names(state, TextAlign.Center)
                }
            }
            // na tela baixa a página rola, mas a cena continua aparecendo
            Spacer(Modifier.height(if (look == PlayerBackground.Sketch) 4.dp else 110.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(9.dp)) {
                if (look == PlayerBackground.Performer) Listening(state.currentUri)
                controls()
            }
        }
    }
}

/** N7.5: na primeira vez de uma música, o Intérprete a ouve antes de dançar. */
@Composable
private fun Listening(uri: String?) {
    val rehearsals = Rehearsals.get(LocalContext.current)
    val text = when (uri) {
        null, rehearsals.show?.uri -> null
        rehearsals.deaf -> "Ele não conseguiu ouvir esta música"
        else -> "Ouvindo a música pela primeira vez…"
    }
    var shown by remember(uri) { mutableStateOf(false) }
    LaunchedEffect(uri) {
        delay(1500) // as já ouvidas ficam prontas antes disso
        shown = true
    }
    // sem ocupar lugar, para os botões não pularem quando ele acaba de ouvir
    Box(Modifier.height(0.dp).wrapContentHeight(Alignment.Bottom, unbounded = true)) {
        if (shown && text != null) Text(text, color = LocalSoftText.current, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

/** O nome e o artista nas cenas, numa linha cada. */
@Composable
private fun Names(state: PlayerUiState, align: TextAlign) {
    Text(state.title.ifEmpty { "Carregando…" }, color = StudioColors.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold, textAlign = align, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (state.artist != null) Text(state.artist, color = LocalSoftText.current, fontSize = 14.sp, textAlign = align, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

internal enum class PlayerSheet { Lyrics, Queue, More, Visual }

internal val AUDIO_TYPES = arrayOf("audio/*")

/** O Android não conhece o tipo dos arquivos .lrc, então todos aparecem. */
private val ANY_FILE = arrayOf("*/*")

/** A capa do arquivo da música (N5.1b) ou, sem ela, o degradê com a nota. */
@Composable
private fun Cover(uri: String?, side: Dp, scene: PlayerScene?) {
    // na troca de música a capa de antes fica até a nova abrir, sem piscar o degradê
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uri) {
        val path = uri?.toUri()?.path
        image = if (path == null) null else withContext(Dispatchers.IO) { BitmapFactory.decodeFile(path)?.asImageBitmap() }
    }
    val place = Modifier.spot(scene?.live) { cover = it }
    if (scene?.look?.background == PlayerBackground.Sketch) {
        // a folha é desenhada pelo fundo, bem neste lugar
        Spacer(place.size(side))
        return
    }
    // deitado, o Intérprete dança no lugar da capa
    if (scene?.look?.background == PlayerBackground.Performer && side > 80.dp) {
        Spacer(place.size(side))
        return
    }
    val vinyl = scene?.disc
    if (vinyl != null) {
        VinylCover(vinyl, side, scene, place) {
            Box(Modifier.fillMaxSize().background(CoverGradient), contentAlignment = Alignment.Center) { CoverImage(image, side / 6) }
        }
        return
    }
    val shape = if (scene?.look?.background == PlayerBackground.World) CircleShape else RoundedCornerShape(if (side < 80.dp) 12.dp else 24.dp)
    Box(
        place
            .size(side)
            .then(if (scene == null) Modifier else Modifier.sceneCover(scene))
            .clip(shape)
            .background(CoverGradient, shape)
            .border(1.dp, Color.White.copy(alpha = 0.1f), shape),
        contentAlignment = Alignment.Center,
    ) {
        CoverImage(image, side / 3)
        if (scene != null) SceneOnCover(scene, Modifier.matchParentSize())
    }
}

@Composable
private fun CoverImage(image: ImageBitmap?, noteSide: Dp) {
    if (image != null) {
        Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    } else {
        Icon(painterResource(R.drawable.ic_music_note), contentDescription = null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(noteSide))
    }
}

private val CoverGradient = Brush.linearGradient(listOf(Color(0xFF4C1D95), StudioColors.Violet.copy(alpha = 0.8f), StudioColors.Cyan.copy(alpha = 0.7f)))

/** O cinza dos textos de apoio do Player; com um fundo desenhado atrás (N7.2), um cinza mais claro. */
internal val LocalSoftText = compositionLocalOf { StudioColors.Muted }

/** Com um fundo desenhado, os textos ganham uma sombra e o cinza clareia, para ler com qualquer capa. */
@Composable
private fun ReadableOver(scene: PlayerScene?, content: @Composable () -> Unit) {
    if (scene?.busy != true) return content()
    val shadow = Shadow(Color.Black.copy(alpha = 0.7f), Offset(0f, 2f), blurRadius = 10f)
    CompositionLocalProvider(LocalSoftText provides Color(0xFFD1D5DB), LocalTextStyle provides LocalTextStyle.current.copy(shadow = shadow), content = content)
}

/**
 * Do título à barra Letra / Fila / Mais. [compact] = celular deitado, onde só cabem uns 230 dp de altura: título e
 * artista numa linha, os tempos ao lado da onda e o efeito na mesma linha de Fila e Mais.
 */
@Composable
private fun PlayerControls(
    state: PlayerUiState,
    connection: PlayerConnection,
    /** Os versos da linha da letra; vazio = ainda lendo, null = sem a linha. */
    verses: List<LyricsText.Line>?,
    line: Int,
    scene: PlayerScene?,
    compact: Boolean,
    /** O botão do efeito fica aqui; nas cenas, ele sobe para a linha da Bolha. */
    effect: Boolean,
    names: Boolean = true,
    onEffect: () -> Unit,
    onStage: () -> Unit,
    onSheet: (PlayerSheet) -> Unit,
) {
    val title = state.title.ifEmpty { "Carregando…" }
    if (names) Text(
        text = buildAnnotatedString {
            append(title)
            if (compact && state.artist != null) {
                withStyle(SpanStyle(color = LocalSoftText.current, fontSize = 16.sp, fontWeight = FontWeight.Normal)) { append("  ${state.artist}") }
            }
        },
        color = StudioColors.Text,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        maxLines = if (compact) 1 else 2,
        overflow = TextOverflow.Ellipsis,
    )
    if (names && !compact && state.artist != null) {
        Text(state.artist, color = LocalSoftText.current, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    // no lugar do botão, espaço para a cabeça do Morador
    if (!compact && effect) EffectButton(state, onClick = onEffect) else if (!compact && names) Spacer(Modifier.height(48.dp))
    Waveform(state, { connection.time }, compact, scene, onSeek = { connection.seekTo(it) })
    TransportControls(state, connection, scene, playSize = if (compact) 64.dp else 72.dp)
    if (verses != null) Box(Modifier.spot(scene?.live) { lyric = it }) { LyricsNowLine(verses, line, compact, onStage) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (compact && effect) EffectButton(state, Modifier.weight(1.5f), onEffect)
        BarButton(R.drawable.ic_lyrics, "Letra", Modifier.weight(1f)) { onSheet(PlayerSheet.Lyrics) }
        BarButton(R.drawable.ic_tab_playlists, state.queueButtonLabel, Modifier.weight(1.2f)) { onSheet(PlayerSheet.Queue) }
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
internal fun EffectButton(state: PlayerUiState, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val label = state.effectLabel
    val color = if (state.comparing) StudioColors.Amber else StudioColors.Violet
    OutlinedButton(
        onClick = onClick,
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f)),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = color.copy(alpha = 0.15f)),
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
        Icon(painterResource(R.drawable.ic_tab_studio), contentDescription = null, tint = effectColor(state), modifier = Modifier.size(18.dp))
    }
}

/** O nome do efeito fica âmbar enquanto toca a música original (N5.3d). */
internal fun effectColor(state: PlayerUiState): Color = if (state.comparing) StudioColors.Amber else StudioColors.VioletLight

@Composable
private fun TransportControls(state: PlayerUiState, connection: PlayerConnection, scene: PlayerScene?, playSize: Dp) {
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
            modifier = Modifier.spot(scene?.live) { play = it }.size(playSize),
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
        val tint = if (on) color else LocalSoftText.current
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
        contentPadding = PaddingValues(horizontal = 4.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .semantics { if (active != null) stateDescription = active },
    ) {
        // com a letra do sistema grande, os três nomes só cabem sem os desenhos
        if (LocalDensity.current.fontScale < 1.2f) {
            Icon(painterResource(icon), contentDescription = null, tint = StudioColors.VioletLight, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, color = StudioColors.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (active != null) {
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier
                    .size(8.dp)
                    .background(dot, CircleShape),
            )
        }
    }
}
