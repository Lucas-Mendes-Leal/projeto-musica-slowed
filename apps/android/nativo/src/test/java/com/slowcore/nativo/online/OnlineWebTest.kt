package com.slowcore.nativo.online

import com.slowcore.studio.OnlineSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnlineWebTest {
    @Test
    fun theButtonFollowsThePageSite() {
        assertEquals(OnlineSource.YT_MUSIC, OnlineWeb.sourceOf("https://music.youtube.com/watch?v=abc&list=RDAMVMabc"))
        assertEquals(OnlineSource.YOUTUBE, OnlineWeb.sourceOf("https://m.youtube.com/watch?v=abc"))
        assertEquals(OnlineSource.YOUTUBE, OnlineWeb.sourceOf("https://www.youtube.com/"))
        assertEquals(OnlineSource.YOUTUBE, OnlineWeb.sourceOf("HTTPS://M.YOUTUBE.COM/results?search_query=x"))
    }

    @Test
    fun otherPagesKeepTheButton() {
        assertNull(OnlineWeb.sourceOf("https://accounts.google.com/signin"))
        assertNull(OnlineWeb.sourceOf("https://soundcloud.com/"))
        assertNull(OnlineWeb.sourceOf("https://music.youtube.com.example.org/"))
        assertNull(OnlineWeb.sourceOf("não é um endereço"))
        assertNull(OnlineWeb.sourceOf(""))
    }

    @Test
    fun theGoogleSignInPageGetsNoOverlay() {
        assertEquals(true, OnlineWeb.isSignInPage("https://accounts.google.com/v3/signin/identifier?continue=x"))
        assertEquals(true, OnlineWeb.isSignInPage("https://accounts.youtube.com/accounts/SetSID"))
        assertEquals(false, OnlineWeb.isSignInPage("https://m.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals(false, OnlineWeb.isSignInPage(null))
    }
}
