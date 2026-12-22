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
    /** N5.3a: o efeito inteiro de uma vez ([ARG_PRESET], [ARG_AMBIENCES] e, no ajuste fino, [ARG_CUSTOM] ou, num salvo, [ARG_SAVED]). */
    const val SET_EFFECT = "slowcore.effect.set"
    const val SET_SAME_VOLUME = "slowcore.sameVolume.set"
    const val SET_CROSSFADE = "slowcore.crossfade.set"
    const val SET_AUTO = "slowcore.auto.set"
    /** N5.3d: ouvir a música como ela é, sem perder o efeito escolhido. */
    const val SET_COMPARING = "slowcore.compare.set"
    const val SET_BPM = "slowcore.bpm.set"
    /** N4.10c: exporta a música atual com o efeito de agora. */
    const val EXPORT = "slowcore.export"

    /** N7.1b: o botão de repetir da notificação ([RepeatButton]). */
    const val TOGGLE_REPEAT = "slowcore.repeat.toggle"

    /** N5.1a: liga ou desliga o aleatório. */
    const val SET_SHUFFLE = "slowcore.shuffle.set"

    /** N5.2b: troca a fila pelas músicas da biblioteca e começa a tocar. */
    const val PLAY_LIST = "slowcore.list.play"

    val ALL = listOf(SET_SECTION, CLEAR_SECTION, SLEEP_MINUTES, SLEEP_END_OF_TRACK, SLEEP_CANCEL, SET_SPEED, TOGGLE_AMBIENCE, SET_EFFECT, SET_SAME_VOLUME, SET_CROSSFADE, SET_AUTO, SET_COMPARING, SET_BPM, EXPORT, SET_SHUFFLE, TOGGLE_REPEAT, PLAY_LIST)

    // argumentos
    const val ARG_START_S = "start"
    const val ARG_END_S = "end"
    const val ARG_ACTIVE = "active"
    const val ARG_MINUTES = "minutes"
    const val ARG_PRESET = "preset"
    const val ARG_AMBIENCE = "ambience"
    /** N5.2e: os ambientes do efeito da playlist, junto com [ARG_PRESET]. */
    const val ARG_AMBIENCES = "ambiences"
    /** N5.3b: os ajustes do "Personalizado" ([AudioSettingsJson]). */
    const val ARG_CUSTOM = "custom"
    /** N5.3c: o preset salvo ([CustomPresetJson]). */
    const val ARG_SAVED = "saved"
    const val ARG_ENABLED = "enabled"
    const val ARG_SECONDS = "seconds"
    /** O ritmo corrigido à mão para a música atual; 0 volta ao detectado. */
    const val ARG_BPM = "bpm"
    const val ARG_URIS = "uris"
    const val ARG_TITLES = "titles"
    const val ARG_INDEX = "index"
    const val ARG_SHUFFLE = "shuffle"

    // estado nos extras da sessão
    const val EXTRA_SECTION_START_S = "section.start"
    const val EXTRA_SECTION_END_S = "section.end"
    const val EXTRA_SECTION_ACTIVE = "section.active"
    const val EXTRA_SLEEP_MODE = "sleep.mode"
    const val EXTRA_SLEEP_END_ELAPSED_MS = "sleep.endAt"
    const val EXTRA_SLEEP_TOTAL_MS = "sleep.total"
    const val EXTRA_SLEEP_FADING = "sleep.fading"
    const val EXTRA_SPEED_PRESET = "speed.preset"
    const val EXTRA_AMBIENCES = "ambiences"
    /** N5.3b: os ajustes da música atual ([AudioSettingsJson]) e se eles vêm do ajuste fino. */
    const val EXTRA_SETTINGS = "settings"
    const val EXTRA_IS_CUSTOM = "settings.custom"
    /** N5.3c: o preset salvo em uso ([CustomPresetJson]); ausente = nenhum. */
    const val EXTRA_SAVED = "settings.saved"
    /** N5.3d: está tocando a música original, para comparar. */
    const val EXTRA_COMPARING = "comparing"
    const val EXTRA_SAME_VOLUME = "sameVolume"
    /** O ganho da música atual em dB; ausente enquanto ela não foi medida. */
    const val EXTRA_SAME_VOLUME_DB = "sameVolume.db"
    /** N4.10a: o ritmo da música atual; 0 = não detectado, ausente enquanto não foi analisada. */
    const val EXTRA_BPM = "rhythm.bpm"
    /** N4.10b: o ritmo corrigido à mão; ausente = vale o detectado. */
    const val EXTRA_BPM_MANUAL = "rhythm.bpm.manual"
    const val EXTRA_AUTO = "auto"
    /** A velocidade que a música atual usa agora (com o Automático, muda de uma para outra). */
    /** N5.1c: quantos segundos o eco soa depois do fim da música. */
    const val EXTRA_TAIL_S = "tailS"
    const val EXTRA_RATE = "rate"
    /** O que o Automático escolheu e por quê; ausente com ele desligado ou no Normal. */
    const val EXTRA_AUTO_TEXT = "auto.text"
    const val EXTRA_SHUFFLED = "shuffled"
    /** N5.1c: a onda da música atual (`TrackWaveform.encode`). */
    const val EXTRA_WAVE = "wave"
    const val EXTRA_CROSSFADE = "crossfade"
    const val EXTRA_CROSSFADE_S = "crossfade.seconds"
}
