package com.slowcore.studio.playlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeCookieExporterTest {

    @Test
    fun detectsLoggedInYouTubeCookiesOnlyWhenAuthCookiePresent() {
        assertFalse(YouTubeCookieExporter.hasYouTubeAuthCookies(null))
        assertFalse(YouTubeCookieExporter.hasYouTubeAuthCookies(""))
        assertFalse(YouTubeCookieExporter.hasYouTubeAuthCookies("VISITOR_INFO1_LIVE=abc; PREF=tz=America.Sao_Paulo"))
        assertFalse(YouTubeCookieExporter.hasYouTubeAuthCookies("SAPISID=; PREF=f4=4000000"))

        assertTrue(YouTubeCookieExporter.hasYouTubeAuthCookies("PREF=tz=UTC; SAPISID=xyz/123"))
        assertTrue(YouTubeCookieExporter.hasYouTubeAuthCookies("__Secure-3PAPISID=token123; YSC=abc"))
        assertTrue(YouTubeCookieExporter.hasYouTubeAuthCookies("LOGIN_INFO=AFmmF2swRQIhAL"))
    }

    @Test
    fun buildsValidNetscapeCookiesFileWithDeduplicationAndSanitization() {
        val txt = YouTubeCookieExporter.buildNetscapeCookiesTxt(
            linkedMapOf(
                ".youtube.com" to "SAPISID=val1; PREF=f1=1; SAPISID=duplicate; BAD\tNAME=x\n; EMPTY=",
                "music.youtube.com" to "LOGIN_INFO=abc123",
            ),
        )
        val lines = txt.lines().filter { it.isNotBlank() }
        assertEquals("# Netscape HTTP Cookie File", lines[0])
        assertEquals(".youtube.com\tTRUE\t/\tTRUE\t0\tSAPISID\tval1", lines[1])
        assertEquals(".youtube.com\tTRUE\t/\tTRUE\t0\tPREF\tf1=1", lines[2])
        assertEquals(".youtube.com\tTRUE\t/\tTRUE\t0\tBADNAME\tx", lines[3])
        assertEquals("music.youtube.com\tFALSE\t/\tTRUE\t0\tLOGIN_INFO\tabc123", lines[4])
        assertEquals(5, lines.size)
    }
}
