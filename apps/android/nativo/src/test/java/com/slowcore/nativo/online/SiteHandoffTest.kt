package com.slowcore.nativo.online

import com.slowcore.nativo.playback.EffectChoice
import org.junit.Assert.assertEquals
import org.junit.Test

class SiteHandoffTest {
    @Test
    fun sendsTheCatalogEffectLikeTheOldScreen() {
        assertEquals(listOf("slowed-reverb", null, null), SiteHandoff.effectOf(EffectChoice("slowed-reverb")))
        assertEquals(listOf("nightcore", "underwater", "rain"), SiteHandoff.effectOf(EffectChoice("nightcore", listOf("underwater", "rain"))))
        // só ambiente: ele vira o preset, sem mistura
        assertEquals(listOf("lofi", null, null), SiteHandoff.effectOf(EffectChoice(ambiences = listOf("lofi"))))
    }

    @Test
    fun normalAndOwnPresetsOpenThePageAsItWas() {
        val none = listOf(null, null, null)
        assertEquals(none, SiteHandoff.effectOf(null))
        assertEquals(none, SiteHandoff.effectOf(EffectChoice()))
    }

    @Test
    fun theRequestOnlyServesItsPageInTime() {
        val pending = SiteHandoff.Pending("https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RDAMVMdQw4w9WgXcQ", "{}", 1_000)
        assertEquals("" to false, SiteHandoff.take(pending, "about:blank", 2_000))
        assertEquals("{}" to true, SiteHandoff.take(pending, "https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RDAMVMdQw4w9WgXcQ", 2_000))
        assertEquals("" to true, SiteHandoff.take(pending, pending.url, 1_000 + SiteHandoff.TTL_MS + 1))
        assertEquals("" to false, SiteHandoff.take(null, pending.url, 2_000))
    }
}
