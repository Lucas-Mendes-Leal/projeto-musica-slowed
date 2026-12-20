package com.slowcore.nativo.ui

import com.slowcore.core.presets.AudioSettings
import com.slowcore.core.presets.PresetCatalog
import com.slowcore.nativo.playback.SpeedChoice
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** N5.3b: um controle do ajuste fino, com os limites do catálogo e o passo do app antigo (`ManualControls.tsx`). */
enum class Knob(
    val label: String,
    limit: String,
    private val step: Double,
    val read: (AudioSettings) -> Double,
    private val write: AudioSettings.(Double) -> AudioSettings,
    val format: (Double) -> String,
) {
    Speed("Velocidade", "speed", 0.01, { it.speed }, { copy(speed = it) }, SpeedChoice::rateLabel),
    Echo("Intensidade do eco", "reverbWet", 0.01, { it.reverbWet }, { copy(reverbWet = it) }, FineTune::percent),
    Bass("Graves", "bassBoostDb", 0.5, { it.bassBoostDb }, { copy(bassBoostDb = it) }, FineTune::decibels),
    Mid("Médios", "midGainDb", 0.5, { it.midGainDb }, { copy(midGainDb = it) }, FineTune::decibels),
    Treble("Agudos", "trebleGainDb", 0.5, { it.trebleGainDb }, { copy(trebleGainDb = it) }, FineTune::decibels),
    LowPass("Abafar agudos", "lowPassHz", 50.0, { it.lowPassHz }, { copy(lowPassHz = it) }, FineTune::frequency),
    HighPass("Corte de graves", "highPassHz", 10.0, { it.highPassHz }, { copy(highPassHz = it) }, FineTune::frequency),
    Warmth("Calor de vinil", "saturation", 0.01, { it.saturation }, { copy(saturation = it) }, FineTune::percent),
    Spin("Velocidade da rotação 8D", "pan8dRateHz", 0.01, { it.pan8dRateHz }, { copy(pan8dRateHz = it) }, FineTune::slowFrequency),
    ;

    private val limits = PresetCatalog.limit(limit)
    val min: Double get() = limits.min
    val max: Double get() = limits.max

    /** O valor do passo mais perto de onde o dedo está. */
    fun snap(value: Double): Double = (min + Math.round((value - min) / step) * step).coerceIn(min, max)

    fun set(settings: AudioSettings, value: Double): AudioSettings = settings.write(snap(value))

    fun text(settings: AudioSettings): String = format(read(settings))
}

object FineTune {
    /** O eco de quem liga a sala com ele em 0, como no app antigo. */
    private const val FIRST_ECHO = 0.25

    val rooms: List<String> get() = PresetCatalog.reverbRoomTypes

    /** "Desligado", "Quarto", "Salão"... */
    fun roomLabel(room: String): String =
        if (room == "none") "Desligado" else PresetCatalog.reverbRoomLabels[room].orEmpty().replaceFirstChar(Char::uppercase)

    fun withRoom(s: AudioSettings, room: String): AudioSettings = when {
        room == "none" -> s.copy(reverbRoom = room, reverbWet = 0.0)
        s.reverbWet > 0 -> s.copy(reverbRoom = room)
        else -> s.copy(reverbRoom = room, reverbWet = FIRST_ECHO)
    }

    /** "0,87x · Salão": a linha do cartão do Personalizado. */
    fun summary(s: AudioSettings): String =
        SpeedChoice.rateLabel(SpeedChoice.engineFor(s).rate) + " · " + if (s.reverbRoom == "none") "Sem eco" else roomLabel(s.reverbRoom)

    fun percent(value: Double): String = "${(value * 100).roundToInt()}%"

    fun decibels(value: Double): String {
        val rounded = Math.round(value * 10) / 10.0
        val sign = if (rounded > 0) "+" else if (rounded < 0) "−" else ""
        return sign + comma("%.1f", abs(rounded)) + " dB"
    }

    fun frequency(hz: Double): String = if (hz < 1000) "${hz.roundToInt()} Hz" else comma("%.1f", hz / 1000) + " kHz"

    fun slowFrequency(hz: Double): String = comma("%.2f", hz) + " Hz"

    private fun comma(format: String, value: Double): String = String.format(Locale.ROOT, format, value).replace('.', ',')
}
