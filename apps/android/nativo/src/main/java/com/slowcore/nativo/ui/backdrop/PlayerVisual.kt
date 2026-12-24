package com.slowcore.nativo.ui.backdrop

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

/** N7.2: os fundos do Player. O [id] fica guardado no aparelho, então não muda. */
enum class PlayerBackground(val id: String, val label: String, val text: String) {
    Classic("classic", "Padrão", "O degradê roxo, parado."),
    Auto("auto", "Automático", "Segue o efeito: chuva no ambiente Chuva, horizonte nos acelerados, fita VHS no Lo-Fi e no Vinil e profundidade nos outros."),
    World("world", "Mundo da Música", "As montanhas são a onda da música, e a capa é a lua. Um viajante anda por elas no passo da batida; cada efeito muda o jeito de ele viajar, e cada ambiente, o lugar."),
    Dive("dive", "Mergulho", "A música é uma descida ao fundo do mar: quanto mais lenta, mais escuro e sozinho. Incline o celular para levar o mergulhador de um lado ao outro. A letra sobe em bolhas e no fim há um tesouro."),
    Sketch("sketch", "Desenhista", "Um boneco de madeira num balanço pinta a capa num mural gigante e assina no fim. Cada efeito muda o lugar e o material; cada ambiente, a cena. Incline o celular para levar o artista de um lado ao outro."),
    Performer("performer", "O Intérprete", "Um corpo de tinta apresenta a música: ele a ouve inteira uma vez e luta, dança, toca ou voa do jeito dela, com ápices e tudo. No fim aparece o quadro que ela pintou."),
    Colors("colors", "Cores da capa", "Luzes nas cores da capa, que andam devagar."),
    Cover("cover", "Capa viva", "A capa grande e um pouco borrada atrás dela mesma, chegando perto e se afastando."),
    Depth("depth", "Profundidade", "Três camadas que andam quando você inclina o celular. A capa inclina junto."),
    Rain("rain", "Chuva no vidro", "Gotas que crescem, se juntam e escorrem, também em cima da capa."),
    Retro("retro", "Horizonte retrô", "Sol, montanhas e uma grade que corre na velocidade do efeito."),
    Stars("stars", "Estrelas", "Estrelas vindo na sua direção, na velocidade do efeito."),
    Dots("dots", "Retícula", "A capa em pontinhos de gibi, que ondulam."),
    Smoke("smoke", "Fumaça", "Fumaça nas cores da capa, subindo devagar."),
    ;

    /** N7.4: os que contam uma história com a onda da música e arrumam a tela do jeito deles. */
    val story: Boolean get() = this == World || this == Dive || this == Sketch || this == Performer

    companion object {
        /** Um fundo desconhecido (de uma versão mais nova, por exemplo) volta ao padrão. */
        fun of(id: String?): PlayerBackground = entries.firstOrNull { it.id == id } ?: Classic
    }
}

/** O que vai para a tela: nunca [PlayerBackground.Auto], que já virou um dos outros. */
data class PlayerLook(val background: PlayerBackground, val vhs: Boolean) {
    companion object {
        fun of(chosen: PlayerBackground, vhs: Boolean, ambiences: List<String>, rate: Double): PlayerLook {
            if (chosen != PlayerBackground.Auto) return PlayerLook(chosen, vhs)
            return PlayerLook(
                when {
                    ambiences.any { it in RAIN } -> PlayerBackground.Rain
                    rate >= FAST_RATE -> PlayerBackground.Retro
                    else -> PlayerBackground.Depth
                },
                vhs || ambiences.any { it in TAPE },
            )
        }

        private val RAIN = setOf("rain", "storm")
        private val TAPE = setOf("lofi", "cassette", "vintage-radio")
        private const val FAST_RATE = 1.08
    }
}

/** A escolha de Mais → Visual do Player, guardada no aparelho. */
class PlayerVisual private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("player_visual", Context.MODE_PRIVATE)

    var background by mutableStateOf(PlayerBackground.of(prefs.getString(KEY_BACKGROUND, null)))
        private set

    /** A camada de fita VHS, que soma com qualquer fundo. */
    var vhs by mutableStateOf(prefs.getBoolean(KEY_VHS, false))
        private set

    /** N7.2b: a capa vira o selo de um disco que gira; também soma com qualquer fundo. */
    var vinyl by mutableStateOf(prefs.getBoolean(KEY_VINYL, false))
        private set

    /** N7.4: o Morador, o bichinho que vive no Player; também soma com qualquer fundo. */
    var pet by mutableStateOf(prefs.getBoolean(KEY_PET, false))
        private set

    internal val live = SceneLive()

    val isOn: Boolean get() = vhs || vinyl || pet || background != PlayerBackground.Classic

    /** "Capa viva + Fita VHS", para a linha do Mais. */
    val summary: String get() = listOfNotNull(background.label, "Morador".takeIf { pet }, "Vinil".takeIf { vinyl }, "Fita VHS".takeIf { vhs }).joinToString(" + ")

    fun choose(background: PlayerBackground) {
        this.background = background
        prefs.edit { putString(KEY_BACKGROUND, background.id) }
    }

    fun useVhs(on: Boolean) {
        vhs = on
        prefs.edit { putBoolean(KEY_VHS, on) }
    }

    fun useVinyl(on: Boolean) {
        vinyl = on
        prefs.edit { putBoolean(KEY_VINYL, on) }
    }

    fun usePet(on: Boolean) {
        pet = on
        prefs.edit { putBoolean(KEY_PET, on) }
    }

    fun turnOff() {
        choose(PlayerBackground.Classic)
        useVhs(false)
        useVinyl(false)
        usePet(false)
    }

    companion object {
        private const val KEY_BACKGROUND = "background"
        private const val KEY_VHS = "vhs"
        private const val KEY_VINYL = "vinyl"
        private const val KEY_PET = "pet"
        private var instance: PlayerVisual? = null

        /** Só na linha da tela. */
        fun get(context: Context): PlayerVisual = instance ?: PlayerVisual(context.applicationContext).also { instance = it }
    }
}
