package com.slowcore.studio

/**
 * Fase 10: botão Repetir da notificação, da tela de bloqueio e de fones/relógios.
 *
 * O app só tem dois estados para mostrar: repetição ligada (música inteira ou trecho) ou
 * desligada. Os números seguem os de `PlaybackStateCompat.REPEAT_MODE_*`, copiados aqui
 * para o mapeamento ser testável sem Android.
 */
object RepeatModeMapper {
    const val REPEAT_MODE_NONE = 0
    const val REPEAT_MODE_ONE = 1
    const val REPEAT_MODE_ALL = 2
    const val REPEAT_MODE_GROUP = 3

    /** Modo que a MediaSession anuncia para o estado do app. */
    fun toSessionMode(repeatOn: Boolean): Int = if (repeatOn) REPEAT_MODE_ONE else REPEAT_MODE_NONE

    /** Qualquer modo diferente de "nenhum" (uma, todas, grupo) conta como ligado. */
    fun isOn(sessionMode: Int): Boolean =
        sessionMode == REPEAT_MODE_ONE || sessionMode == REPEAT_MODE_ALL || sessionMode == REPEAT_MODE_GROUP

    /**
     * Um pedido de modo (ex.: fone ou relógio) só vira o comando de alternar quando muda
     * o estado de verdade; pedir "ligado" com tudo ligado não desliga por engano.
     */
    fun needsToggle(requestedMode: Int, currentOn: Boolean): Boolean = isOn(requestedMode) != currentOn
}
