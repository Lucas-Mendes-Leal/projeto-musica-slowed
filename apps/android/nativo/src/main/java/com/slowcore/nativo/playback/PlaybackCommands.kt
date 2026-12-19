package com.slowcore.nativo.playback

/**
 * N4.1c/N4.2b: os comandos que a tela manda para o [PlaybackService] além dos padrões do Media3
 * (tocar, pular, repetir...), e os campos do estado que o serviço devolve nos "extras" da sessão.
 */
object PlaybackCommands {
    const val SET_SECTION = "slowcore.section.set"
    const val CLEAR_SECTION = "slowcore.section.clear"
    const val SLEEP_MINUTES = "slowcore.sleep.minutes"
    const val SLEEP_END_OF_TRACK = "slowcore.sleep.endOfTrack"
    const val SLEEP_CANCEL = "slowcore.sleep.cancel"
    const val SET_SPEED = "slowcore.speed.set"
    const val TOGGLE_AMBIENCE = "slowcore.ambience.toggle"
    const val SET_SAME_VOLUME = "slowcore.sameVolume.set"
    const val SET_CROSSFADE = "slowcore.crossfade.set"

    val ALL = listOf(SET_SECTION, CLEAR_SECTION, SLEEP_MINUTES, SLEEP_END_OF_TRACK, SLEEP_CANCEL, SET_SPEED, TOGGLE_AMBIENCE, SET_SAME_VOLUME, SET_CROSSFADE)

    // argumentos
    const val ARG_START_S = "start"
    const val ARG_END_S = "end"
    const val ARG_ACTIVE = "active"
    const val ARG_MINUTES = "minutes"
    const val ARG_PRESET = "preset"
    const val ARG_AMBIENCE = "ambience"
    const val ARG_ENABLED = "enabled"
    const val ARG_SECONDS = "seconds"

    // estado nos extras da sessão
    const val EXTRA_SECTION_START_S = "section.start"
    const val EXTRA_SECTION_END_S = "section.end"
    const val EXTRA_SECTION_ACTIVE = "section.active"
    const val EXTRA_SLEEP_MODE = "sleep.mode"
    const val EXTRA_SLEEP_END_ELAPSED_MS = "sleep.endAt"
    const val EXTRA_SLEEP_FADING = "sleep.fading"
    const val EXTRA_SPEED_PRESET = "speed.preset"
    const val EXTRA_AMBIENCES = "ambiences"
    const val EXTRA_SAME_VOLUME = "sameVolume"
    /** O ganho da música atual em dB; ausente enquanto ela não foi medida. */
    const val EXTRA_SAME_VOLUME_DB = "sameVolume.db"
    /** N4.10a: o ritmo da música atual; 0 = não detectado, ausente enquanto não foi analisada. */
    const val EXTRA_BPM = "rhythm.bpm"
    const val EXTRA_CROSSFADE = "crossfade"
    const val EXTRA_CROSSFADE_S = "crossfade.seconds"
}
