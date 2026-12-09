package com.slowcore.studio.playlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeUrlValidatorTest {

    @Test
    fun acceptsYouTubeWatchShortsEmbedLiveAndYouTubeMusicUrls() {
        val watch = YouTubeUrlValidator.validate(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL999&si=track",
        )
        assertEquals(
            YouTubeValidationResult.Valid(
                videoId = "dQw4w9WgXcQ",
                canonicalUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            ),
            watch,
        )

        val short = YouTubeUrlValidator.validate("https://youtu.be/abcDEF12345?t=12")
        assertEquals(
            YouTubeValidationResult.Valid(
                videoId = "abcDEF12345",
                canonicalUrl = "https://www.youtube.com/watch?v=abcDEF12345",
            ),
            short,
        )

        val ytMusic = YouTubeUrlValidator.validate("https://music.youtube.com/watch?v=trk987654")
        assertEquals(
            YouTubeValidationResult.Valid(
                videoId = "trk987654",
                canonicalUrl = "https://www.youtube.com/watch?v=trk987654",
            ),
            ytMusic,
        )

        val shorts = YouTubeUrlValidator.validate("https://m.youtube.com/shorts/shrt123456")
        assertEquals(
            YouTubeValidationResult.Valid(
                videoId = "shrt123456",
                canonicalUrl = "https://www.youtube.com/watch?v=shrt123456",
            ),
            shorts,
        )

        val live = YouTubeUrlValidator.validate("youtube.com/live/live_123456")
        assertEquals(
            YouTubeValidationResult.Valid(
                videoId = "live_123456",
                canonicalUrl = "https://www.youtube.com/watch?v=live_123456",
            ),
            live,
        )
    }

    @Test
    fun rejectsDrmServicesAndNonVideoOrUnsafePayloads() {
        val spotify = YouTubeUrlValidator.validate("https://open.spotify.com/track/123456")
        assertTrue(spotify is YouTubeValidationResult.DrmBlocked)
        assertEquals("Spotify Web", (spotify as YouTubeValidationResult.DrmBlocked).serviceName)

        val deezer = YouTubeUrlValidator.validate("https://www.deezer.com/track/999")
        assertTrue(deezer is YouTubeValidationResult.DrmBlocked)

        assertTrue(YouTubeUrlValidator.validate("https://soundcloud.com/artist/track") is YouTubeValidationResult.Invalid)
        assertTrue(YouTubeUrlValidator.validate("https://www.youtube.com/") is YouTubeValidationResult.Invalid)
        assertTrue(YouTubeUrlValidator.validate("https://www.youtube.com/watch?v=bad;rm+-rf") is YouTubeValidationResult.Invalid)
        assertTrue(YouTubeUrlValidator.validate("--exec touch /tmp/x") is YouTubeValidationResult.Invalid)
        assertTrue(YouTubeUrlValidator.validate("   ") is YouTubeValidationResult.Invalid)
    }

    @Test
    fun sanitizesTitlesAndBuildsSafeFileNames() {
        assertEquals(
            "Minha Faixa Demo",
            YouTubeUrlValidator.sanitizeTitle("  Minha\tFaixa\nDemo  ", "Fallback"),
        )
        assertEquals("Fallback", YouTubeUrlValidator.sanitizeTitle("   ", "Fallback"))

        val longTitle = "A".repeat(140)
        val trimmed = YouTubeUrlValidator.sanitizeTitle(longTitle, "Fallback")
        assertEquals(120, trimmed.length)
        assertTrue(trimmed.endsWith("..."))

        assertEquals(
            "yt_abc-123_XYZ.m4a",
            YouTubeUrlValidator.buildSafeAudioFileName("abc-123_XYZ", "M4A"),
        )
        assertEquals(
            "yt_audio.m4a",
            YouTubeUrlValidator.buildSafeAudioFileName("../../evil", "../sh"),
        )
        assertEquals(
            "thumb_abc-123_XYZ.webp",
            YouTubeUrlValidator.buildSafeThumbnailFileName("abc-123_XYZ", "WEBP"),
        )
        assertEquals(
            "thumb_audio.jpg",
            YouTubeUrlValidator.buildSafeThumbnailFileName("../../evil", "exe"),
        )
    }
}
