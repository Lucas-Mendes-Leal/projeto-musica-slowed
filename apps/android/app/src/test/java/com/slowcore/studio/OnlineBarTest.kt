package com.slowcore.studio

import org.junit.Assert.assertEquals
import org.junit.Test

class OnlineBarTest {
    @Test
    fun marksTheRightChipForEachSource() {
        assertEquals(OnlineBarChip.YOUTUBE, OnlineBarChip.activeFor(OnlineSource.YOUTUBE, "https://soundcloud.com"))
        assertEquals(OnlineBarChip.YT_MUSIC, OnlineBarChip.activeFor(OnlineSource.YT_MUSIC, null))
        assertEquals(OnlineBarChip.SOUNDCLOUD, OnlineBarChip.activeFor(OnlineSource.LINKS, "https://m.soundcloud.com/discover"))
        assertEquals(OnlineBarChip.BANDCAMP, OnlineBarChip.activeFor(OnlineSource.LINKS, "https://artista.bandcamp.com/album/x"))
        assertEquals(OnlineBarChip.LINK, OnlineBarChip.activeFor(OnlineSource.LINKS, "https://exemplo.org/player"))
        // Domínio parecido não engana: só o próprio domínio ou subdomínio conta
        assertEquals(OnlineBarChip.LINK, OnlineBarChip.activeFor(OnlineSource.LINKS, "https://fakesoundcloud.com"))
        assertEquals(OnlineBarChip.LINK, OnlineBarChip.activeFor(OnlineSource.LINKS, "texto qualquer"))
    }

    @Test
    fun collapsedLabelShowsTheSiteName() {
        assertEquals("YouTube", OnlineBarChip.collapsedLabel(OnlineSource.YOUTUBE, null))
        assertEquals("SoundCloud", OnlineBarChip.collapsedLabel(OnlineSource.LINKS, "https://soundcloud.com/x"))
        assertEquals("exemplo.org", OnlineBarChip.collapsedLabel(OnlineSource.LINKS, "https://www.exemplo.org/player"))
        assertEquals("Link", OnlineBarChip.collapsedLabel(OnlineSource.LINKS, ""))
    }
}
