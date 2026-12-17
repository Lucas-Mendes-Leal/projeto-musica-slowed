package com.slowcore.nativo.playback

/**
 * N4.1c: os comandos que a tela manda para o [PlaybackService] além dos padrões do Media3
 * (tocar, pular, repetir...), e os campos do estado que o serviço devolve nos "extras" da sessão.
 */
object PlaybackCommands {
    const val SET_SECTION = "slowcore.section.set"
    const val CLEAR_SECTION = "slowcore.section.clear"
    const val SLEEP_MINUTES = "slowcore.sleep.minutes"
    const val SLEEP_END_OF_TRACK = "slowcore.sleep.endOfTrack"
    const val SLEEP_CANCEL = "slowcore.sleep.cancel"

    val ALL = listOf(SET_SECTION, CLEAR_SECTION, SLEEP_MINUTES, SLEEP_END_OF_TRACK, SLEEP_CANCEL)

    // argumentos
    const val ARG_START_S = "start"
    const val ARG_END_S = "end"
    const val ARG_ACTIVE = "active"
    const val ARG_MINUTES = "minutes"

    // estado nos extras da sessão
    const val EXTRA_SECTION_START_S = "section.start"
    const val EXTRA_SECTION_END_S = "section.end"
    const val EXTRA_SECTION_ACTIVE = "section.active"
    const val EXTRA_SLEEP_MODE = "sleep.mode"
    const val EXTRA_SLEEP_END_ELAPSED_MS = "sleep.endAt"
    const val EXTRA_SLEEP_FADING = "sleep.fading"
}
