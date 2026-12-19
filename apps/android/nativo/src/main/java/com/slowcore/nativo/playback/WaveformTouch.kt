package com.slowcore.nativo.playback

/** N5.1c: as contas da onda na tela, as de `WaveformView.tsx`. Medidas em dp, como os px do app antigo. */
object WaveformTouch {
    /** A margem interna: as barrinhas começam e terminam aqui. */
    const val PADDING = 12f

    /** Encostar a até 8 dp do começo das barrinhas (ou na margem) volta para 0:00. */
    private const val SNAP_TO_START = 8f

    /** A posição (0 a 1) do dedo sobre as barrinhas. */
    fun ratio(x: Float, width: Float): Float {
        val inner = width - PADDING * 2
        if (inner <= 0) return if (width > 0) (x / width).coerceIn(0f, 1f) else 0f
        if (x - PADDING <= SNAP_TO_START) return 0f
        return ((x - PADDING) / inner).coerceIn(0f, 1f)
    }

    /** Quantas barrinhas já tocaram: conta quando o meio da barrinha ficou para trás. */
    fun played(progress: Float, bars: Int): Int = (0 until bars).count { (it + 0.5f) / bars <= progress }

    /** A altura de uma barrinha (0 a 1); as baixinhas não somem. */
    fun height(thousandths: Int): Float = maxOf(12, Math.round(thousandths / 10f)) / 100f
}
