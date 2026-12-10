package com.slowcore.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RepeatModeMapperTest {

    @Test
    fun anunciaUmaMusicaQuandoLigadoENenhumQuandoDesligado() {
        assertEquals(RepeatModeMapper.REPEAT_MODE_ONE, RepeatModeMapper.toSessionMode(true))
        assertEquals(RepeatModeMapper.REPEAT_MODE_NONE, RepeatModeMapper.toSessionMode(false))
    }

    @Test
    fun umaTodasOuGrupoContamComoLigado() {
        assertTrue(RepeatModeMapper.isOn(RepeatModeMapper.REPEAT_MODE_ONE))
        assertTrue(RepeatModeMapper.isOn(RepeatModeMapper.REPEAT_MODE_ALL))
        assertTrue(RepeatModeMapper.isOn(RepeatModeMapper.REPEAT_MODE_GROUP))
        assertFalse(RepeatModeMapper.isOn(RepeatModeMapper.REPEAT_MODE_NONE))
        assertFalse(RepeatModeMapper.isOn(-1))
    }

    @Test
    fun soAlternaQuandoOPedidoMudaOEstado() {
        assertTrue(RepeatModeMapper.needsToggle(RepeatModeMapper.REPEAT_MODE_ONE, currentOn = false))
        assertTrue(RepeatModeMapper.needsToggle(RepeatModeMapper.REPEAT_MODE_NONE, currentOn = true))
        assertFalse(RepeatModeMapper.needsToggle(RepeatModeMapper.REPEAT_MODE_ALL, currentOn = true))
        assertFalse(RepeatModeMapper.needsToggle(RepeatModeMapper.REPEAT_MODE_NONE, currentOn = false))
    }

    @Test
    fun comandoDeRepetirPassaPelaPonte() {
        val received = mutableListOf<String>()
        val handler: (String) -> Unit = { cmd -> received.add(cmd) }
        MediaControlBridge.register(handler)
        try {
            assertTrue(MediaControlBridge.dispatch(MediaControlBridge.COMMAND_TOGGLE_REPEAT))
            assertEquals(listOf("toggleRepeat"), received)
        } finally {
            MediaControlBridge.unregister(handler)
        }
    }
}
