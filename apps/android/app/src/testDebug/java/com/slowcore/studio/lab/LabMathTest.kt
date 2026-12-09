package com.slowcore.studio.lab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LabMathTest {
    @Test
    fun `volume em dBFS`() {
        assertEquals(0.0, LabMath.toDbfs(1.0), 1e-9)
        assertEquals(-6.02, LabMath.toDbfs(0.5), 0.01)
        assertEquals(LabMath.SILENCE_DBFS, LabMath.toDbfs(0.0), 0.0)
        val window = RmsWindow()
        window.add(shortArrayOf(16384, -16384, 16384, -16384), 4)
        assertEquals(-6.02, window.dbfs(), 0.01)
        window.reset()
        assertEquals(LabMath.SILENCE_DBFS, window.dbfs(), 0.0)
    }

    @Test
    fun `bloco mudo tolera ruido de arredondamento`() {
        assertTrue(LabMath.isSilent(shortArrayOf(0, 1, -2, 2), 4))
        assertFalse(LabMath.isSilent(shortArrayOf(0, 3), 2))
        // só olha o trecho lido
        assertTrue(LabMath.isSilent(shortArrayOf(0, 0, 900), 2))
    }

    @Test
    fun `atraso entre copia e saida do mesmo quadro`() {
        // quadro 48000 copiado em t=1,000 s; saída anunciou o quadro 47040 em t=1,100 s,
        // então o quadro 48000 sai em 1,120 s: atraso de 120 ms
        val ms = LabMath.latencyMs(
            recFramePos = 48_000,
            recNanos = 1_000_000_000,
            trackFramePos = 47_040,
            trackNanos = 1_100_000_000,
            sampleRate = 48_000,
        )
        assertEquals(120.0, ms, 1e-6)
    }

    @Test
    fun mediana() {
        assertNull(LabMath.median(emptyList()))
        assertEquals(2.0, LabMath.median(listOf(3.0, 1.0, 2.0))!!, 0.0)
        assertEquals(2.5, LabMath.median(listOf(4.0, 1.0, 2.0, 3.0))!!, 0.0)
    }
}
