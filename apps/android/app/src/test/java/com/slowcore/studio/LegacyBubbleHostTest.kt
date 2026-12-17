package com.slowcore.studio

import com.slowcore.studio.bubble.BubbleHost
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** N3.2b: a Bolha, agora no módulo, manda ao WebView os mesmos comandos de antes. */
class LegacyBubbleHostTest {
    private val sent = mutableListOf<String>()
    private val handler: (String) -> Unit = { sent += it }

    @After
    fun tearDown() {
        MediaControlBridge.unregister()
        MediaControlBridge.resetEffectState()
    }

    @Test
    fun presetAndAmbienceBecomeTheSameWebViewCommands() {
        MediaControlBridge.register(handler)
        assertTrue(LegacyBubbleHost.setPreset("nightcore"))
        assertTrue(LegacyBubbleHost.toggleAmbience("rain"))
        assertEquals(
            listOf(MediaCommandScript.setPresetCommand("nightcore"), MediaCommandScript.toggleAmbienceCommand("rain")),
            sent,
        )
        assertEquals(listOf("setPreset:nightcore", "toggleAmbience:rain"), sent)
    }

    @Test
    fun unknownIdsAreRefusedWithoutReachingTheWebView() {
        MediaControlBridge.register(handler)
        assertFalse(LegacyBubbleHost.toggleAmbience("nightcore")) // velocidade não é ambiente
        assertFalse(LegacyBubbleHost.setPreset("x');alert(1);//"))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun withoutThePageTheCommandFails() {
        assertFalse(LegacyBubbleHost.setPreset("nightcore"))
    }

    @Test
    fun effectStateComesFromTheBridge() {
        assertSame(MediaControlBridge.effectState, LegacyBubbleHost.effectState)
    }

    @Test
    fun withoutAnInstalledHostTheBubbleDoesNothing() {
        val none = BubbleHost.None
        assertFalse(none.setPreset("nightcore"))
        assertFalse(none.hasAppSession)
        assertFalse(none.isAppPlaying)
        assertEquals(SleepTimerMode.OFF, none.getSleepTimerState().mode)
    }
}
