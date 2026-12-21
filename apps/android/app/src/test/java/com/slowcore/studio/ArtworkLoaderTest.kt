package com.slowcore.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Separado do PlaybackDetailsTest quando os detalhes foram para o :core:data (N5.6b). */
class ArtworkLoaderTest {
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
