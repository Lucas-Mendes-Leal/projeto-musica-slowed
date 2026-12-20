package com.slowcore.nativo.download

import com.slowcore.studio.playlist.DownloadProgressState
import com.slowcore.studio.playlist.DownloadStage
import com.slowcore.studio.playlist.YouTubeUrlValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadsTest {
    private fun message(link: String, online: Boolean, saved: Boolean) =
        offlineMessage(YouTubeUrlValidator.validate(link), { online }, { saved })

    @Test
    fun saysOfflineOnlyWhenTheInternetIsNeeded() {
        val link = "https://youtu.be/aqz-KE-bpKQ"
        assertEquals(OFFLINE, message(link, online = false, saved = false))
        assertNull(message(link, online = true, saved = false))
        assertNull(message(link, online = false, saved = true)) // "já está na sua playlist"
        // link errado e serviço com DRM têm a mensagem deles, com ou sem internet
        assertNull(message("isto não é um link", online = false, saved = false))
        assertNull(message("https://open.spotify.com/track/abc", online = false, saved = false))
    }

    /** O andamento chega várias vezes por segundo: reler a biblioteca a cada um pesaria no celular. */
    @Test
    fun progressDoesNotRereadTheLibraryButTheEndAndOtherChangesDo() {
        var state = DownloadProgressState()
        val ticks = DownloadTicks { state }
        assertTrue(ticks.songsMayHaveChanged()) // uma importação, sem download
        state = DownloadProgressState(DownloadStage.DOWNLOADING, 10, busy = true)
        assertFalse(ticks.songsMayHaveChanged())
        state = DownloadProgressState(DownloadStage.DOWNLOADING, 11, busy = true)
        assertFalse(ticks.songsMayHaveChanged())
        assertTrue(ticks.songsMayHaveChanged()) // uma importação no meio do download
        state = DownloadProgressState(DownloadStage.DONE, 100, trackId = "yt-a")
        assertTrue(ticks.songsMayHaveChanged())
    }
}
