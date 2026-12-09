package com.slowcore.studio.studio

import com.slowcore.studio.audiofx.PresetCatalog
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BufferPumpTest {

    @Test
    fun `fila guarda em ordem, da a volta no anel e descarta o excesso`() {
        val fifo = PcmFifo(6)
        assertEquals(4, fifo.write(shortArrayOf(1, 2, 3, 4), 4))
        val out = ShortArray(3)
        assertEquals(3, fifo.read(out, 3, 0))
        assertArrayEquals(shortArrayOf(1, 2, 3), out)
        // 1 ocupado + 5 livres: dos 6 que chegam, só 5 entram
        assertEquals(5, fifo.write(shortArrayOf(5, 6, 7, 8, 9, 10), 6))
        val all = ShortArray(6)
        assertEquals(6, fifo.read(all, 6, 0))
        assertArrayEquals(shortArrayOf(4, 5, 6, 7, 8, 9), all)
        assertEquals(0, fifo.read(all, 6, 0))
    }

    @Test
    fun `aparar mantem o mais novo para voltar ao vivo`() {
        val fifo = PcmFifo(8)
        fifo.write(shortArrayOf(1, 2, 3, 4, 5), 5)
        fifo.trimTo(2)
        val out = ShortArray(2)
        assertEquals(2, fifo.read(out, 2, 0))
        assertArrayEquals(shortArrayOf(4, 5), out)
        fifo.write(shortArrayOf(9), 1)
        fifo.clear()
        assertEquals(0, fifo.buffered)
    }

    @Test
    fun `leitura espera o audio chegar`() {
        val fifo = PcmFifo(4)
        val writer = Thread {
            Thread.sleep(50)
            fifo.write(shortArrayOf(7, 8), 2)
        }.apply { start() }
        val out = ShortArray(4)
        assertEquals(2, fifo.read(out, 4, 2_000))
        writer.join()
    }

    @Test
    fun `bomba pausa acima de 6 s e retoma abaixo de 2 s`() {
        val pump = BufferPump(highMs = 6_000, lowMs = 2_000)
        assertEquals(BufferPump.Action.NONE, pump.decide(5_999))
        assertEquals(BufferPump.Action.PAUSE_SOURCE, pump.decide(6_000))
        assertTrue(pump.pausedByUs)
        assertEquals(BufferPump.Action.NONE, pump.decide(6_500)) // não repete o pause
        assertEquals(BufferPump.Action.NONE, pump.decide(2_001))
        assertEquals(BufferPump.Action.PLAY_SOURCE, pump.decide(2_000))
        assertFalse(pump.pausedByUs)
        assertEquals(BufferPump.Action.NONE, pump.decide(1_000)) // só retoma o que ela pausou
    }

    @Test
    fun `usuario mexeu no app e a bomba esquece a pausa dela`() {
        val pump = BufferPump()
        pump.decide(7_000)
        pump.forget()
        assertFalse(pump.pausedByUs)
        assertEquals(BufferPump.Action.NONE, pump.decide(0))
    }

    @Test
    fun `taxa de reproducao do disco e limites`() {
        assertEquals(40_800, VinylPlan.playbackRateHz(48_000, 0.85f))
        assertEquals(48_000, VinylPlan.playbackRateHz(48_000, null))
        assertEquals(24_000, VinylPlan.playbackRateHz(48_000, 0.2f)) // limite 0,5×
        assertEquals(47_520, VinylPlan.playbackRateHz(48_000, 1.3f)) // mais rápido é impossível ao vivo
        assertEquals(1_000, VinylPlan.samplesToMs(96_000, 48_000, 2))
    }

    @Test
    fun `fim natural da faixa mantem a fila, pulo descarta`() {
        assertTrue(VinylPlan.isNaturalEnd(positionMs = 178_000, durationMs = 180_000))
        assertFalse(VinylPlan.isNaturalEnd(positionMs = 60_000, durationMs = 180_000))
        assertFalse(VinylPlan.isNaturalEnd(positionMs = null, durationMs = 180_000))
        assertFalse(VinylPlan.isNaturalEnd(positionMs = 178_000, durationMs = null))
    }

    @Test
    fun `velocidade do Slowed de verdade vem do catalogo oficial`() {
        val catalog = PresetCatalog.parse(File("src/main/assets/${PresetCatalog.ASSET_NAME}").readText())
        assertEquals(0.85f, StudioModePlanner.slowedRealSpeed(catalog)!!, 0.001f)
    }
}
