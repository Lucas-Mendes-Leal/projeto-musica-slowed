package com.slowcore.nativo.playback

/** N4.1c: o que fazer quando uma música da fila não toca. */
object PlaybackErrors {
    /**
     * Erros de leitura do arquivo (faixa 2000–2999 do Media3: não encontrado, sem permissão, leitura
     * falhou) tiram a música da fila. Erros de formato ou de áudio não tiram: a pessoa vê a música.
     */
    fun dropFromQueue(errorCode: Int): Boolean = errorCode in 2000..2999

    /** N5.2b: erros de formato ou de decodificação: a música fica na fila, mas a próxima continua. */
    fun skipToNext(errorCode: Int): Boolean = errorCode in 3000..4999
}
