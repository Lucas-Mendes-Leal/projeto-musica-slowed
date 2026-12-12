package com.slowcore.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackDetailsTest {

    @Test
    fun positionWalksAtTheSongSpeedAndStopsAtTheEnd() {
        val details = PlaybackDetails.parse(
            """{"positionMs":10000,"durationMs":60000,"speed":0.85,"playing":true,"canNext":true}""",
            nowMs = 1_000,
        )!!
        assertTrue(details.canSeek)
        assertTrue(details.canNext)
        assertFalse(details.canPrevious)
        assertEquals(18_500L, details.positionAt(11_000).let { (it + 5) / 10 * 10 })
        assertEquals(60_000L, details.positionAt(1_000_000))
        assertEquals(10_000L, details.copy(playing = false).positionAt(11_000))
    }

    @Test
    fun rejectsBadJsonAndWeirdNumbers() {
        assertNull(PlaybackDetails.parse("nada", 0))
        val odd = PlaybackDetails.parse("""{"positionMs":-5,"durationMs":-1,"speed":99}""", 0)!!
        assertEquals(0L, odd.positionMs)
        assertFalse(odd.canSeek)
        assertEquals(1f, odd.speed)
    }

    @Test
    fun onlyKnownCommandsBecomeJavascript() {
        assertEquals(
            "window.__SLOWCORE_ANDROID_CONTROL__?.next?.()",
            MediaCommandScript.build(MediaControlBridge.COMMAND_NEXT),
        )
        assertEquals(
            "window.__SLOWCORE_ANDROID_CONTROL__?.seekTo?.(42500 / 1000)",
            MediaCommandScript.build(MediaCommandScript.seekCommand(42_500)),
        )
        assertNull(MediaCommandScript.build("seekTo:alert(1)"))
        assertNull(MediaCommandScript.build("seekTo:-3"))
        assertNull(MediaCommandScript.build("seekTo"))
        assertNull(MediaCommandScript.build("alert"))
    }

    @Test
    fun artworkComesOnlyFromThePlaylistFolderOrYouTube() {
        assertEquals("thumb_1.jpg", ArtworkLoader.localFileName("https://appassets.androidplatform.net/playlist/thumb_1.jpg"))
        assertNull(ArtworkLoader.localFileName("https://appassets.androidplatform.net/playlist/../x.db"))
        assertNull(ArtworkLoader.localFileName("https://exemplo.com/a.jpg"))
        assertTrue(ArtworkLoader.isYouTubeThumbnail("https://i.ytimg.com/vi/abc/hqdefault.jpg"))
        assertFalse(ArtworkLoader.isYouTubeThumbnail("http://i.ytimg.com/vi/abc/hqdefault.jpg"))
        assertFalse(ArtworkLoader.isYouTubeThumbnail("https://i.ytimg.com.exemplo.com/a.jpg"))
    }
}
