package com.slowcore.nativo.discover

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Os mesmos endereços do `WebHandoffPlannerTest` do app antigo. */
class YouTubeMusicLinksTest {
    @Test
    fun radioOfTheVideoOrASearch() {
        assertEquals("https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RDAMVMdQw4w9WgXcQ", YouTubeMusicLinks.radio(" dQw4w9WgXcQ ", "Música", "Banda"))
        assertEquals("https://music.youtube.com/search?q=Can%C3%A7%C3%A3o+Banda+Exemplo", YouTubeMusicLinks.radio("", "Canção", "Banda Exemplo"))
        assertEquals("https://music.youtube.com/search?q=Can%C3%A7%C3%A3o+Azul+%7C+Banda+Exemplo", YouTubeMusicLinks.radio("curto", "Canção Azul | Banda Exemplo", "banda exemplo"))
        assertNull(YouTubeMusicLinks.radio("", "   ", null))
    }

    @Test
    fun watchOnlyWithAVideo() {
        assertEquals("https://music.youtube.com/watch?v=dQw4w9WgXcQ", YouTubeMusicLinks.watch("dQw4w9WgXcQ"))
        assertNull(YouTubeMusicLinks.watch("javascript:x"))
        assertNull(YouTubeMusicLinks.watch(null))
    }

    @Test
    fun cleansAndLimitsTheSearch() {
        assertEquals("Nome da faixa", YouTubeMusicLinks.query("  Nome \n  da   faixa ", null))
        assertEquals(120, YouTubeMusicLinks.query("a".repeat(300), null)!!.length)
    }
}
