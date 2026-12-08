package com.slowcore.studio

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaControlBridgeTest {

    @After
    fun tearDown() {
        MediaControlBridge.unregister()
    }

    @Test
    fun registersDispatchesAndRespectsHandlerIdentityOnUnregister() {
        assertFalse(MediaControlBridge.dispatch(MediaControlBridge.COMMAND_PLAY))

        val received = mutableListOf<String>()
        val handler: (String) -> Unit = { cmd -> received.add(cmd) }
        val otherHandler: (String) -> Unit = { _ -> }

        MediaControlBridge.register(handler)
        assertTrue(MediaControlBridge.dispatch(MediaControlBridge.COMMAND_PLAY))
        assertTrue(MediaControlBridge.dispatch(MediaControlBridge.COMMAND_PAUSE))
        assertTrue(MediaControlBridge.dispatch(MediaControlBridge.COMMAND_STOP))
        assertEquals(listOf("play", "pause", "stop"), received)

        // Ignora unregister de outro callback
        MediaControlBridge.unregister(otherHandler)
        assertTrue(MediaControlBridge.dispatch(MediaControlBridge.COMMAND_TOGGLE))

        MediaControlBridge.unregister(handler)
        assertFalse(MediaControlBridge.dispatch(MediaControlBridge.COMMAND_PLAY))
    }
}
