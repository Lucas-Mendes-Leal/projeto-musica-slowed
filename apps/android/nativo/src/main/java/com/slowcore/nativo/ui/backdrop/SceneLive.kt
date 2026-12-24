package com.slowcore.nativo.ui.backdrop

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import com.slowcore.nativo.playback.PlayerUiState
import com.slowcore.nativo.ui.backdrop.dive.Pace
import com.slowcore.studio.SleepTimerMode
import kotlin.math.abs
import kotlin.math.exp

/** O jeito da música com o efeito de agora, de 0 a 1 cada, trocando aos poucos. */
internal class Mood {
    enum class Kind { Normal, Slowed, Sped, Nightcore }

    var kind = Kind.Normal
        private set
    var slowed = 0f
        private set
    var sped = 0f
        private set
    var nightcore = 0f
        private set

    /** N7.6: além de lenta, muito lenta (Super e Ultra Slowed); soma com [slowed]. */
    var deep = 0f
        private set
    private var deeper = false

    fun aim(rate: Double) {
        kind = of(rate)
        deeper = rate <= DEEP_RATE
    }

    /** A troca de efeito já terminou. */
    val settled: Boolean get() = abs(deep - if (deeper) 1f else 0f) + abs(slowed - if (kind == Kind.Slowed) 1f else 0f) + abs(sped - if (kind == Kind.Sped) 1f else 0f) + abs(nightcore - if (kind == Kind.Nightcore) 1f else 0f) < 0.02f

    fun step(seconds: Float) = move(1 - exp(-seconds * 2.4f))

    /** Troca de uma vez, sem animação. */
    fun snap() = move(1f)

    private fun move(by: Float) {
        deep = lerp(deep, if (deeper) 1f else 0f, by)
        slowed = lerp(slowed, if (kind == Kind.Slowed) 1f else 0f, by)
        sped = lerp(sped, if (kind == Kind.Sped) 1f else 0f, by)
        nightcore = lerp(nightcore, if (kind == Kind.Nightcore) 1f else 0f, by)
    }

    companion object {
        private const val DEEP_RATE = 0.785

        fun of(rate: Double): Kind = when {
            rate <= 0.93 -> Kind.Slowed
            rate >= 1.22 -> Kind.Nightcore
            rate >= 1.05 -> Kind.Sped
            else -> Kind.Normal
        }
    }
}

/**
 * N7.4: o que os visuais com história sabem do momento: onde a música está, o efeito, os lugares da tela e o dedo. Um só
 * para o app, para o Morador continuar de onde estava ao trocar de aba. Só na linha da tela.
 */
internal class SceneLive {
    /** Onde ficam, na tela inteira, as partes em que os desenhos se apoiam; null = fora da tela. */
    class Spots {
        var cover: Rect? = null
        var wave: Rect? = null
        var play: Rect? = null
        var lyric: Rect? = null

        fun clear() {
            cover = null
            wave = null
            play = null
            lyric = null
        }
    }

    val spots = Spots()
    val mood = Mood()
    val pet = Pet()
    var playing = false

    /** A posição em segundos da música, andando sem os degraus das leituras do tocador (4 por segundo). */
    private var at = 0f

    /** O quanto a última leitura estava à frente de [at]. */
    private var drift = 0f
    private var total = 1f

    /** O dedo arrastando a onda (0 a 1). */
    var dragged: Float? = null
        private set

    val progress: Float get() = (at / total).coerceIn(0f, 1f)

    /** [progress], ou o lugar do dedo. */
    val shown: Float get() = dragged ?: progress

    /**
     * O quanto da história já passou (0 a 1): ela acaba um pouco antes da música, senão o fim (o tesouro, a assinatura) não
     * seria visto, ainda mais quando a passagem suave emenda a próxima.
     */
    val told: Float get() = tellAt(progress)

    /** [told], ou o lugar do dedo. */
    val toldShown: Float get() = tellAt(shown)

    private var tail = 0f

    private fun tellAt(progress: Float) = (progress * total / (total - minOf(tail, total * 0.15f))).coerceIn(0f, 1f)

    /** O verso de agora, em pedaços curtos que ainda não subiram (Mergulho). */
    val words = ArrayDeque<String>()

    /** Muda quando algo muda com a música parada, para a tela ser desenhada de novo. */
    var tick by mutableIntStateOf(0)
        private set

    /** Com a música parada, os desenhos ainda terminam o que estavam fazendo. */
    var awake by mutableStateOf(false)

    /** O segundo da música, ou o do dedo na onda. */
    val secondsShown: Double get() = (dragged?.let { it * total } ?: at).toDouble()

    /** Os ambientes ligados. */
    var ambiences: List<String> = emptyList()

    /** N7.7: qual das 7 velocidades está ligada. */
    var pace = Pace.Normal

    /** [late] = quanto a música andou desde que a posição foi lida; [walking] = [step] está andando entre as leituras. */
    fun feed(positionMs: Long, durationMs: Long, late: Float = 0f, walking: Boolean = true) {
        total = (durationMs / 1000f).coerceAtLeast(1f)
        val now = positionMs / 1000f + late
        drift = now - at
        if (abs(drift) > JUMP_S || !playing || !walking) {
            at = now
            drift = 0f
        }
    }

    fun step(seconds: Float, rate: Float) {
        if (playing) {
            // acerta a diferença aos poucos, sem a cena dar um pulinho a cada leitura
            val fix = drift * (1 - exp(-seconds * 1.5f))
            drift -= fix
            at = minOf(total, at + seconds * rate + fix)
        }
        mood.step(seconds)
    }

    var uri: String? = null
        private set
    private var index = -1
    private var liked: Pair<String?, Boolean>? = null

    /** A música mudou? O Morador se assusta com quem pula e comemora a que chegou ao fim ([overlapS] = passagem suave). */
    fun song(uri: String?, index: Int, overlapS: Int, rate: Float) {
        tail = (overlapS + END_S) * rate
        if (uri == this.uri && index == this.index) return
        if (this.uri != null) pet.songChanged(ended = playing && total - at < (overlapS + 1.5f) * rate.coerceAtLeast(1f))
        this.uri = uri
        this.index = index
        words.clear()
    }

    fun favorite(uri: String?, on: Boolean) {
        val before = liked
        liked = uri to on
        if (on && before == uri to false) {
            pet.favorited()
            touched()
        }
    }

    /** Pontos da tela por unidade de desenho (360 por tela). */
    var unit = 1f

    private fun places(story: SongStory, density: Float): Pet.Places? {
        val wave = spots.wave ?: return null
        val play = spots.play ?: return null
        fun Rect.on(share: Float) = Pet.Place((left + width * share) / unit, top / unit + 1)
        return Pet.Places(
            play = play.on(0.5f),
            // na capa pequena do Mergulho ele não cabe
            cover = spots.cover?.takeIf { it.width > 100 * density }?.on(0.36f),
            lyric = spots.lyric?.on(0.74f),
            hang = Pet.Place((wave.left + wave.width * 0.24f) / unit, wave.bottom / unit - 4),
            waveLeft = wave.left / unit,
            waveWidth = wave.width / unit,
            waveAt = { x -> (wave.top + wave.height * WaveHills.height(story, (x * unit - wave.left) / wave.width)) / unit + 1 },
        )
    }

    /** Com "Remover animações" do Android, ele só fica sentado no play. */
    fun restPet(story: SongStory, density: Float) {
        places(story, density)?.let { pet.rest(it) }
    }

    fun stepPet(seconds: Float, story: SongStory, density: Float, state: PlayerUiState) {
        pet.step(
            seconds,
            places(story, density) ?: return,
            progress = shown,
            playing = state.isPlaying,
            dragging = dragged != null,
            sleepy = when (state.sleepMode) {
                SleepTimerMode.OFF -> null
                SleepTimerMode.DURATION -> 1 - ((state.sleepEndElapsedMs - SystemClock.elapsedRealtime()).toFloat() / state.sleepTotalMs.coerceIn(60_000, 600_000)).coerceIn(0f, 1f)
                SleepTimerMode.END_OF_TRACK -> progress
            },
        )
    }

    fun drag(to: Float?) {
        dragged = to
        touched()
    }

    fun sing(line: String?) {
        words.clear()
        // "[Música]" e parecidos não são versos
        if (!line.isNullOrBlank() && !(line.startsWith('[') && line.endsWith(']'))) words.addAll(pieces(line))
    }

    fun touched() {
        awake = true
        tick++
    }

    /** Desenha de novo, sem ligar o relógio: com "Remover animações", a cena só acompanha as leituras da posição. */
    fun redraw() {
        tick++
    }

    companion object {
        private const val JUMP_S = 1.5f

        /** O tempo com a história já terminada na tela. */
        private const val END_S = 3

        /** Palavras curtas sobem juntas; cada bolha leva uns 12 caracteres. */
        fun pieces(line: String): List<String> = buildList {
            // o japonês e o chinês não separam as palavras: corta em pedaços
            for (word in line.split(' ').filter { it.isNotBlank() }.flatMap { if (wide(it) > 16) it.chunked(if (wide(it) > it.length) 6 else 16) else listOf(it) }) {
                val last = lastOrNull()
                if (last != null && wide(last) + wide(word) < 12) set(size - 1, "$last $word") else add(word)
            }
        }

        /** As letras do Oriente ocupam o dobro. */
        private fun wide(text: String) = text.sumOf { if (it.code >= 0x2E80) 2 else 1 }
    }
}

/** A onda da música em forma de morros: a altura do chão em cada ponto, em partes da altura do desenho (0 = em cima). */
internal object WaveHills {
    /** A altura do desenho, em unidades de 360 por tela. */
    const val HIGH = 34f

    fun height(story: SongStory, u: Float): Float = (27 - story.force(u) * 17) / HIGH
}

/** Conta à cena onde esta parte da tela está. */
internal fun Modifier.spot(live: SceneLive?, put: SceneLive.Spots.(Rect) -> Unit): Modifier =
    if (live == null) this else {
        var before: Rect? = null
        onGloballyPositioned {
            val now = Rect(it.positionInRoot(), Size(it.size.width.toFloat(), it.size.height.toFloat()))
            live.spots.put(now)
            // o lugar mudou (girou, rolou): com a música parada, a cena precisa ser refeita
            if (now != before) live.touched()
            before = now
        }
    }

