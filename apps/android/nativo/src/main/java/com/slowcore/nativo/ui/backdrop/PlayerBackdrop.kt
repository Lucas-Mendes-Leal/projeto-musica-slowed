package com.slowcore.nativo.ui.backdrop

import android.animation.ValueAnimator
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withScale
import androidx.core.net.toUri
import com.slowcore.nativo.playback.PlayerTime
import com.slowcore.nativo.playback.PlayerUiState
import com.slowcore.nativo.ui.StudioColors
import com.slowcore.nativo.ui.backdrop.dive.Pace
import com.slowcore.nativo.ui.backdrop.mural.SketchBoard
import com.slowcore.nativo.ui.backdrop.performer.Rehearsals
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** N7.2a: o visual escolhido para a música atual. O fundo e a capa desenham com o mesmo relógio. */
@Stable
class PlayerScene internal constructor(
    internal val look: PlayerLook,
    internal val backdrop: Backdrop?,
    internal val tape: Tape?,
    internal val vinyl: Vinyl?,
    internal val time: FloatState,
    internal val playing: Boolean,
    internal val live: SceneLive,
    /** N7.4: o relevo da música, para os visuais com história e o Morador; null = sem uso ou ainda lendo. */
    internal val story: SongStory?,
    internal val pet: PetArt?,
) {
    /** O fundo que desenha a cena conta com espaço livre em cima da onda. */
    val scenic: Boolean get() = look.background.story

    /** O disco não cabe na capa pequena do Mergulho e do Intérprete nem na folha do Desenhista. */
    internal val disc: Vinyl? get() = vinyl.takeUnless { look.background == PlayerBackground.Dive || look.background == PlayerBackground.Sketch || look.background == PlayerBackground.Performer }

    /** Lido por quem desenha, para redesenhar a cada passo e também quando algo muda com a música parada. */
    internal fun now(): Float {
        live.tick
        return time.floatValue
    }

    /** Atrás do texto há imagem, e não só o fundo escuro. */
    val busy: Boolean get() = look.background != PlayerBackground.Classic
}

/** [covered] = uma janela cobre a tela: o fundo para, mesmo com a música tocando. */
@Composable
fun rememberPlayerScene(state: PlayerUiState, time: () -> PlayerTime, covered: Boolean, favorite: Boolean): PlayerScene {
    val visual = PlayerVisual.get(LocalContext.current)
    val live = visual.live
    val moving = state.isPlaying && !covered
    val rate = if (state.comparing) 1.0 else state.rate ?: state.effect.engine.rate
    val look = PlayerLook.of(visual.background, visual.vhs, state.ambienceIds, rate)
    val density = LocalDensity.current
    live.unit = LocalWindowInfo.current.containerSize.let { minOf(it.width, it.height) }.coerceAtLeast(1) / StoryBackdrop.WIDTH
    val dive = look.background == PlayerBackground.Dive
    val performer = look.background == PlayerBackground.Performer
    val sketch = look.background == PlayerBackground.Sketch
    val lively = performer || dive || sketch || look.background == PlayerBackground.World
    val tape = remember(look.vhs, density) { if (look.vhs) Tape(density) else null }
    val art = rememberCoverArt(state.coverUri, needed = look.background != PlayerBackground.Classic || visual.pet)
    val tilt = rememberTilt(active = moving && (look.background == PlayerBackground.Depth || dive || sketch), quick = dive || sketch)
    val told = rememberStory(state, art, needed = look.background.story || visual.pet, sketch = sketch)
    val rehearsals = Rehearsals.get(LocalContext.current)
    val backdrop = if (look.background.story) {
        // o Intérprete ouve a música por conta própria: não recomeça quando o relevo dela chega
        remember(look.background, if (performer) told?.art else told) { told?.let { Backdrop.of(look.background, it.art, tilt, it.story, live, rehearsals) } }
    } else {
        remember(look.background, art) { art?.let { Backdrop.of(look.background, it, tilt, SongStory.of(null, null, 0), live) } }
    }
    val pet = remember(visual.pet, told?.art) { if (visual.pet) told?.let { PetArt(it.art.palette) } else null }
    val vinyl = remember(visual.vinyl) { if (visual.vinyl) Vinyl() else null }
    if (look.background.story || visual.pet) Follow(live, state, time, rate, favorite, told)
    if (lively) Rehearse(rehearsals, live, state, rate, dance = performer)
    val animated = backdrop?.animated == true || tape != null || vinyl != null || pet != null
    SteadyScreen(lively && moving)
    val clock = rememberBackdropTime((moving && animated) || (live.awake && !covered), if (lively) BackdropPace.BODY_MS else BackdropPace.CALM_MS) {
        live.step(it, rate.toFloat())
        if (moving || backdrop is StoryBackdrop) backdrop?.step(it, rate.toFloat())
        if (moving) vinyl?.step(it, rate.toFloat())
        if (pet != null && told != null) live.stepPet(it, told.story, density.density, state)
        live.awake = !state.isPlaying && ((backdrop as? StoryBackdrop)?.busy == true || (pet != null && live.pet.restless) || !live.mood.settled)
    }
    return remember(look, backdrop, tape, vinyl, clock, state.isPlaying, told, pet) { PlayerScene(look, backdrop, tape, vinyl, clock, state.isPlaying, live, told?.story, pet) }
}

/** O relevo da música junto da capa dela, para os dois trocarem ao mesmo tempo. */
private class Told(val art: CoverArt, val story: SongStory)

@Composable
private fun rememberStory(state: PlayerUiState, art: CoverArt?, needed: Boolean, sketch: Boolean): Told? {
    var told by remember { mutableStateOf<Told?>(null) }
    val path = state.coverUri?.toUri()?.path.orEmpty()
    LaunchedEffect(needed, sketch, art, path, state.wave, state.currentUri, state.durationMs / 1000) {
        // na troca de música, espera a capa nova: a de antes ficaria com o relevo da nova por um instante
        if (!needed || art == null || art !== CoverArt.ready[path] || state.durationMs <= 0) return@LaunchedEffect
        told = withContext(Dispatchers.Default) {
            val story = SongStory.of(state.wave, state.currentUri, state.durationMs)
            if (sketch) SketchBoard.prepare(art, story.seed) // o roteiro do Desenhista demora
            Told(art, story)
        }
    }
    return told.takeIf { needed }
}

/** Conta à cena o que muda no tocador. */
@Composable
private fun Follow(live: SceneLive, state: PlayerUiState, time: () -> PlayerTime, rate: Double, favorite: Boolean, told: Told?) {
    val kind = Mood.of(rate)
    val speed by rememberUpdatedState(rate.toFloat())
    LaunchedEffect(state.durationMs, state.isPlaying, state.currentUri, state.index, state.crossfade) {
        snapshotFlow(time).collect { now ->
            live.playing = state.isPlaying
            live.song(state.currentUri, state.index, state.crossfade.takeIf { it.enabled }?.seconds ?: 0, speed)
            val walking = ValueAnimator.areAnimatorsEnabled()
            live.feed(now.ms, state.durationMs, if (state.isPlaying && now.readMs > 0) (SystemClock.elapsedRealtime() - now.readMs).coerceIn(0, 500) / 1000f * speed else 0f, walking)
            if (!state.isPlaying) live.touched() else if (!walking) live.redraw()
        }
    }
    LaunchedEffect(rate, told) {
        val before = live.mood.kind
        live.mood.aim(rate)
        if (kind != before) live.pet.effectChanged(kind)
        if (!state.isPlaying) live.touched()
    }
    LaunchedEffect(state.currentUri, favorite) { live.favorite(state.currentUri, favorite) }
}

/** N7.5: pede para ouvir a música de agora e já a próxima; com [dance], também a coreografia do Intérprete. */
@Composable
private fun Rehearse(rehearsals: Rehearsals, live: SceneLive, state: PlayerUiState, rate: Double, dance: Boolean) {
    val uri = state.currentUri
    val words = rehearsals.wordsFor(uri)
    val style = rehearsals.styleOf(uri)
    // com a passagem suave, a próxima entra por cima do fim: ele agradece antes
    val overlap = if (state.crossfade.enabled && state.hasNext && !state.repeatTrack) state.crossfade.seconds * rate else 0.0
    val finish = if (overlap > 0) ((state.durationMs / 1000.0 - overlap) * 2).roundToInt() / 2.0 else Double.MAX_VALUE
    LaunchedEffect(uri, state.nextUri, words, style, finish, dance, state.durationMs > 0) {
        if (uri != null && state.durationMs > 0) rehearsals.want(uri, state.nextUri, finish, dance)
    }
    val pace = Pace.of(state.speedPresetId.takeUnless { state.comparing || state.auto || state.isCustom }, rate)
    LaunchedEffect(state.ambienceIds, pace) {
        live.ambiences = state.ambienceIds
        live.pace = pace
        live.touched()
    }
    LaunchedEffect(rehearsals.show, rehearsals.song) { live.touched() }
    DisposableEffect(rehearsals) { onDispose { rehearsals.rest() } }
}

/** O fundo, atrás do Player inteiro. */
@Composable
fun PlayerBackdrop(scene: PlayerScene, modifier: Modifier = Modifier) {
    Box(modifier.clipToBounds()) {
        val backdrop = scene.backdrop
        if (scene.look.background == PlayerBackground.Classic) {
            Spacer(
                Modifier
                    .fillMaxSize()
                    .drawBehind { drawRect(Brush.verticalGradient(0f to StudioColors.Violet.copy(alpha = 0.2f), 0.5f to StudioColors.Violet.copy(alpha = 0f))) },
            )
        } else if (backdrop != null) {
            // na troca de música ou de fundo, o novo aparece aos poucos
            key(backdrop) {
                val shown = remember { Animatable(0f) }
                LaunchedEffect(Unit) { shown.animateTo(1f, tween(500)) }
                Spacer(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = shown.value }
                        .drawBehind {
                            val t = scene.now()
                            translate(left = if (scene.tape == null) 0f else Tape.shake(t) * density) { with(backdrop) { draw(t) } }
                        },
                )
            }
        }
        val tape = scene.tape
        if (tape != null) {
            val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            Spacer(Modifier.fillMaxSize().drawBehind { with(tape) { draw(scene.now(), top.toPx(), scene.playing, sign = !scene.scenic) } })
        }
    }
}

/** O movimento da capa e o que brilha em volta dela. */
fun Modifier.sceneCover(scene: PlayerScene): Modifier {
    val backdrop = scene.backdrop ?: return this
    return when (scene.look.background) {
        PlayerBackground.Depth -> graphicsLayer {
            scene.now() // redesenha a cada passo
            rotationY = backdrop.coverTilt.x
            rotationX = backdrop.coverTilt.y
            cameraDistance = 12f
        }
        // solta a capa do fundo, que é a mesma imagem
        PlayerBackground.Cover -> if (scene.disc != null) this else shadow(18.dp, RoundedCornerShape(24.dp), ambientColor = Color.Black, spotColor = Color.Black)
        PlayerBackground.Retro -> drawBehind { with(backdrop) { paintAroundCover(round = scene.disc != null) } }
        else -> this
    }
}

/** O que fica em cima da capa: gotas, reflexos e as linhas da fita. */
@Composable
fun SceneOnCover(scene: PlayerScene, modifier: Modifier = Modifier) {
    if (scene.backdrop == null && scene.tape == null) return
    Spacer(
        modifier.drawBehind {
            val t = scene.now()
            scene.backdrop?.run { paintOnCover(t) }
            scene.tape?.run { drawLines() }
        },
    )
}

/** O Morador, por cima do Player; os toques passam por ele (ver [petTouch]). */
@Composable
fun PlayerPet(scene: PlayerScene, modifier: Modifier = Modifier) {
    val pet = scene.pet ?: return
    Spacer(
        modifier.drawBehind {
            scene.now()
            val live = scene.live
            if (live.spots.play == null) return@drawBehind
            if (!ValueAnimator.areAnimatorsEnabled()) scene.story?.let { live.restPet(it, density) }
            val unit = live.unit
            drawIntoCanvas {
                it.nativeCanvas.withScale(unit, unit) { pet.draw(this, live.pet, live.mood, live.playing, size.width / unit, size.height / unit) }
            }
        },
    )
}

/** O toque no Morador é dele; em volta, os botões continuam funcionando. O olhar dele acompanha o dedo. */
fun Modifier.petTouch(scene: PlayerScene?): Modifier {
    if (scene?.pet == null) return this
    val live = scene.live
    var origin = Offset.Zero
    return onGloballyPositioned { origin = it.positionInRoot() }.pointerInput(live) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            fun place(at: Offset) = Pet.Place((at.x + origin.x) / live.unit, (at.y + origin.y) / live.unit)
            val at = place(down.position)
            live.pet.finger = at
            val mine = live.spots.play != null && live.pet.touches(at.x, at.y)
            if (mine) {
                live.pet.poke()
                live.touched()
            }
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                live.pet.finger = place(change.position)
                if (mine) change.consume()
            } while (change.pressed)
            live.pet.finger = null
        }
    }
}

/** 17 · Fita VHS: linhas de TV, a faixa que desce, "PLAY" no canto e uma tremida rara. Soma com qualquer fundo. */
internal class Tape(density: Density) {
    private val lines = with(density) {
        val high = (3 * this.density).roundToInt().coerceAtLeast(2)
        val image = createBitmap(1, high)
        for (y in 0 until high) image.setPixel(0, y, if (y < high / 2) 0x47000000 else 0)
        ShaderBrush(BitmapShader(image, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT))
    }

    fun DrawScope.drawLines() = drawRect(lines)

    private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textSize = 15 * density.density
        letterSpacing = 0.08f
    }

    /** "PLAY" ou "PAUSE", com as cores fora do lugar, na altura do botão da Bolha. */
    private fun DrawScope.drawSign(top: Float, playing: Boolean) = drawIntoCanvas {
        val x = 20 * density
        val y = top + 33 * density
        for ((shift, color) in SIGN) {
            letters.color = color
            it.nativeCanvas.drawText(if (playing) "PLAY" else "PAUSE", x + (20 + shift) * density, y, letters)
            val left = x + shift * density
            val high = 11 * density
            if (playing) {
                val arrow = Path().apply {
                    moveTo(left, y - high)
                    lineTo(left + high, y - high / 2)
                    lineTo(left, y)
                    close()
                }
                drawPath(arrow, Color(color))
            } else {
                for (i in 0..1) drawRect(Color(color), Offset(left + i * 6 * density, y - high), Size(3.5f * density, high))
            }
        }
    }

    /** [sign]: nas cenas, o botão do efeito já ocupa o canto do "PLAY". */
    fun DrawScope.draw(t: Float, top: Float, playing: Boolean, sign: Boolean) {
        drawLines()
        if (sign) drawSign(top, playing)
        val band = size.height * 0.14f
        translate(top = t % BAND_S / BAND_S * (size.height + band) - band) {
            drawRect(
                Brush.verticalGradient(0f to Color.White.copy(alpha = 0f), 0.4f to Color.White.copy(alpha = 0.07f), 0.5f to Color.White.copy(alpha = 0.13f), 1f to Color.White.copy(alpha = 0f), startY = 0f, endY = band),
                size = Size(size.width, band),
            )
        }
    }

    companion object {
        const val BAND_S = 6f

        private val SIGN = listOf(1.2f to 0x99FF00FF.toInt(), -1.2f to 0x9900FFFF.toInt(), 0f to 0xE6FFFFFF.toInt())

        /** O quanto a imagem sai do lugar, em dp: duas tremidas rápidas a cada 7 segundos. */
        fun shake(t: Float): Float = when (t % 7f) {
            in 5.00f..5.07f -> 3f
            in 5.07f..5.14f -> -2f
            in 5.60f..5.66f -> 2f
            else -> 0f
        }
    }
}
