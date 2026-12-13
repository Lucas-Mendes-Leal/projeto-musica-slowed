package com.slowcore.studio

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test
    fun buildsSleepStopAndCancelScriptsSafely() {
        assertEquals(
            "window.__SLOWCORE_ANDROID_CONTROL__?.sleepStop?.()",
            MediaCommandScript.build(MediaControlBridge.COMMAND_SLEEP_STOP),
        )
        assertEquals(
            "window.__SLOWCORE_ANDROID_CONTROL__?.sleepCancel?.()",
            MediaCommandScript.build(MediaControlBridge.COMMAND_SLEEP_CANCEL),
        )
        assertEquals(
            "window.__SLOWCORE_ANDROID_CONTROL__?.sleepStop?.(20)",
            MediaCommandScript.build(MediaCommandScript.sleepStopCommand(20)),
        )
        assertEquals(
            "window.__SLOWCORE_ANDROID_CONTROL__?.sleepStop?.(0)",
            MediaCommandScript.build(MediaCommandScript.sleepStopCommand(0)),
        )
        assertNull(MediaCommandScript.build("sleepStop:999"))
        assertNull(MediaCommandScript.build("sleepStop:abc"))
    }
}
