package com.slowcore.studio

import org.junit.Assert.assertEquals
import org.junit.Test

class StartTabPlannerTest {

    @Test
    fun opensPlaylistsWhenDeviceHasSavedTracksAndLocalOtherwise() {
        assertEquals(InitialAppTab.PLAYLISTS, StartTabPlanner.choose(hasSavedTracks = true))
        assertEquals(InitialAppTab.LOCAL, StartTabPlanner.choose(hasSavedTracks = false))
    }
}
