package com.slowcore.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedUrlParserTest {

    @Test
    fun parsesYouTuBeShortUrlWithEmbeddedTextAndTrailingPunctuation() {
        val parsed = SharedUrlParser.parse(
            "Ouça essa música (https://youtu.be/dQw4w9WgXcQ?t=42&si=track123).",
        )
        assertTrue(parsed is SharedTarget.YouTubeMobile)
        assertEquals(
            "https://m.youtube.com/watch?v=dQw4w9WgXcQ&t=42",
            (parsed as SharedTarget.YouTubeMobile).url,
        )
    }

    @Test
    fun normalizesDesktopShortsAndEmbedYouTubeLinksToMobile() {
        val watch = SharedUrlParser.parse(
            "https://www.youtube.com/watch?v=abc123&list=PL1&si=foo",
        )
        assertEquals(
            SharedTarget.YouTubeMobile("https://m.youtube.com/watch?v=abc123&list=PL1"),
            watch,
        )

        val shorts = SharedUrlParser.parse("https://youtube.com/shorts/xyz789?feature=share")
        assertEquals(
            SharedTarget.YouTubeMobile("https://m.youtube.com/shorts/xyz789"),
            shorts,
        )

        val embed = SharedUrlParser.parse("http://www.youtube.com/embed/vid99?autoplay=1")
        assertEquals(
            SharedTarget.YouTubeMobile("https://m.youtube.com/watch?v=vid99&autoplay=1"),
            embed,
        )
    }

    @Test
    fun preservesYouTubeMusicHostAndRemovesTrackingParams() {
        val parsed = SharedUrlParser.parse(
            "https://music.youtube.com/watch?v=track01&list=RDAM&si=secret",
        )
        assertEquals(
            SharedTarget.YouTubeMusic("https://music.youtube.com/watch?v=track01&list=RDAM"),
            parsed,
        )
    }

    @Test
    fun classifiesSoundCloudBandcampAndOpenHtml5Players() {
        val sc = SharedUrlParser.parse("Confira: https://on.soundcloud.com/abcDEF")
        assertEquals(
            SharedTarget.WebPlayer("https://on.soundcloud.com/abcDEF", "soundcloud"),
            sc,
        )

        val bc = SharedUrlParser.parse("https://artista.bandcamp.com/track/demo")
        assertEquals(
            SharedTarget.WebPlayer("https://artista.bandcamp.com/track/demo", "bandcamp"),
            bc,
        )

        val radio = SharedUrlParser.parse("http://radio.exemplo.org/stream.mp3")
        assertEquals(
            SharedTarget.WebPlayer("http://radio.exemplo.org/stream.mp3", "html5"),
            radio,
        )
    }

    @Test
    fun detectsDrmRestrictedPlatformsClearly() {
        val spotify = SharedUrlParser.parse("https://open.spotify.com/track/123?si=456")
        assertTrue(spotify is SharedTarget.DrmRestricted)
        assertEquals("Spotify Web", (spotify as SharedTarget.DrmRestricted).serviceName)

        val shortSpotify = SharedUrlParser.parse("https://spotify.link/demoTrack")
        assertEquals(
            "Spotify Web",
            (shortSpotify as SharedTarget.DrmRestricted).serviceName,
        )

        val deezer = SharedUrlParser.parse("https://www.deezer.com/br/track/999")
        assertEquals("Deezer", (deezer as SharedTarget.DrmRestricted).serviceName)

        val apple = SharedUrlParser.parse("https://music.apple.com/br/album/demo/1")
        assertEquals("Apple Music", (apple as SharedTarget.DrmRestricted).serviceName)

        val tidal = SharedUrlParser.parse("https://listen.tidal.com/track/123")
        assertEquals("TIDAL", (tidal as SharedTarget.DrmRestricted).serviceName)

        val amazon = SharedUrlParser.parse("https://music.amazon.com.br/albums/demo")
        assertEquals("Amazon Music", (amazon as SharedTarget.DrmRestricted).serviceName)
    }

    @Test
    fun rejectsMissingMalformedOrNonHttpInputs() {
        assertEquals(SharedTarget.Invalid, SharedUrlParser.parse(null))
        assertEquals(SharedTarget.Invalid, SharedUrlParser.parse("   "))
        assertEquals(SharedTarget.Invalid, SharedUrlParser.parse("apenas texto sem link"))
        assertEquals(SharedTarget.Invalid, SharedUrlParser.parse("javascript:alert(1)"))
        assertEquals(SharedTarget.Invalid, SharedUrlParser.parse("file:///sdcard/music.mp3"))
    }

    @Test
    fun parsesTypedUserInputWithOrWithoutHttpsScheme() {
        val bareSoundCloud = SharedUrlParser.parseUserInput("soundcloud.com/artista/faixa")
        assertEquals(
            SharedTarget.WebPlayer("https://soundcloud.com/artista/faixa", "soundcloud"),
            bareSoundCloud,
        )

        val bareYouTube = SharedUrlParser.parseUserInput("youtu.be/abc123?si=xyz")
        assertEquals(
            SharedTarget.YouTubeMobile("https://m.youtube.com/watch?v=abc123"),
            bareYouTube,
        )

        val bareSpotify = SharedUrlParser.parseUserInput("open.spotify.com/track/123")
        assertTrue(bareSpotify is SharedTarget.DrmRestricted)
        assertEquals("Spotify Web", (bareSpotify as SharedTarget.DrmRestricted).serviceName)

        assertEquals(SharedTarget.Invalid, SharedUrlParser.parseUserInput("apenas busca solta"))
        assertEquals(SharedTarget.Invalid, SharedUrlParser.parseUserInput("   "))
    }
}
