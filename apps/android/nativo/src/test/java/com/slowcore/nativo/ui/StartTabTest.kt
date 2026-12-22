package com.slowcore.nativo.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class StartTabTest {
    @Test
    fun opensInPlaylistsOnlyWhenThereAreSongs() {
        assertEquals(AppTab.Playlists, StartTab.choose(appPlaying = false, sitePlaying = false, hasTracks = true))
        assertEquals(AppTab.Player, StartTab.choose(appPlaying = false, sitePlaying = false, hasTracks = false))
    }

    @Test
    fun opensWhereTheMusicIsPlaying() {
        assertEquals(AppTab.Player, StartTab.choose(appPlaying = true, sitePlaying = false, hasTracks = true))
        assertEquals(AppTab.Online, StartTab.choose(appPlaying = false, sitePlaying = true, hasTracks = true))
    }
}
