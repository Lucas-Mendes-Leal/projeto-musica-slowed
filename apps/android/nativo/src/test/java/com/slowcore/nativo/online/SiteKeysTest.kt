package com.slowcore.nativo.online

import android.view.KeyEvent
import com.slowcore.studio.MediaCommandScript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SiteKeysTest {
    @Test
    fun playPauseKeysBecomePageCommands() {
        assertEquals("window.__SLOWCORE_ANDROID_CONTROL__?.play?.()", MediaCommandScript.build(SiteKeys.commandFor(KeyEvent.KEYCODE_MEDIA_PLAY)!!))
        assertEquals("window.__SLOWCORE_ANDROID_CONTROL__?.pause?.()", MediaCommandScript.build(SiteKeys.commandFor(KeyEvent.KEYCODE_MEDIA_PAUSE)!!))
        assertEquals("window.__SLOWCORE_ANDROID_CONTROL__?.toggle?.()", MediaCommandScript.build(SiteKeys.commandFor(KeyEvent.KEYCODE_HEADSETHOOK)!!))
        assertEquals("window.__SLOWCORE_ANDROID_CONTROL__?.toggle?.()", MediaCommandScript.build(SiteKeys.commandFor(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)!!))
    }

    @Test
    fun keysTheSiteDoesNotHaveStayWithTheApp() {
        assertNull(SiteKeys.commandFor(KeyEvent.KEYCODE_MEDIA_NEXT))
        assertNull(SiteKeys.commandFor(KeyEvent.KEYCODE_MEDIA_PREVIOUS))
        assertNull(SiteKeys.commandFor(KeyEvent.KEYCODE_VOLUME_UP))
    }
}
