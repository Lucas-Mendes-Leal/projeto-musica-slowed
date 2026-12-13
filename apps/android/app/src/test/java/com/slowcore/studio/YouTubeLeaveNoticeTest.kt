package com.slowcore.studio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeLeaveNoticeTest {
    private val video = "https://m.youtube.com/watch?v=abc123"

    @Test
    fun `avisa ao sair com o YouTube ou YouTube Music tocando`() {
        assertTrue(YouTubeLeaveNotice.shouldShow(true, video, 0))
        assertTrue(YouTubeLeaveNotice.shouldShow(true, "https://music.youtube.com/watch?v=abc123", 2))
    }

    @Test
    fun `nao avisa pausado, em outro site ou depois do limite`() {
        assertFalse(YouTubeLeaveNotice.shouldShow(false, video, 0))
        assertFalse(YouTubeLeaveNotice.shouldShow(true, "https://m.soundcloud.com/artista/faixa", 0))
        assertFalse(YouTubeLeaveNotice.shouldShow(true, null, 0))
        assertFalse(YouTubeLeaveNotice.shouldShow(true, video, YouTubeLeaveNotice.MAX_TIMES))
    }
}
