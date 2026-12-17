package com.slowcore.studio.audiofx

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioSessionRegistryTest {

    @Test
    fun ignoresOwnAppAndInvalidSessions() {
        val registry = AudioSessionRegistry("com.slowcore.studio")
        assertFalse(registry.onOpen(0, "com.outro.player"))
        assertFalse(registry.onOpen(-1, "com.outro.player"))
        assertFalse(registry.onOpen(55, "com.slowcore.studio"))
        assertTrue(registry.active().isEmpty())
    }

    @Test
    fun mostRecentOpenedSessionIsTheTarget() {
        val registry = AudioSessionRegistry("com.slowcore.studio")
        assertTrue(registry.onOpen(10, "com.player.a"))
        assertTrue(registry.onOpen(20, "com.player.b"))
        assertFalse("mesmo anúncio repetido não muda nada", registry.onOpen(20, "com.player.b"))
        assertEquals(20, registry.resolveTarget(globalMixFallback = false)?.sessionId)

        // Reanunciar a sessão 10 a torna a mais recente
        registry.onOpen(10, "com.player.a")
        assertEquals(10, registry.mostRecent()?.sessionId)

        assertTrue(registry.onClose(10))
        assertFalse(registry.onClose(10))
        assertEquals(20, registry.mostRecent()?.sessionId)
    }

    @Test
    fun globalMixOnlyWhenUserOptsInAndNothingAnnounced() {
        val registry = AudioSessionRegistry("com.slowcore.studio")
        assertNull(registry.resolveTarget(globalMixFallback = false))
        val global = registry.resolveTarget(globalMixFallback = true)
        assertEquals(0, global?.sessionId)
        assertEquals(SessionSource.GLOBAL_MIX, global?.source)

        registry.onOpen(42, "com.player.a")
        assertEquals(42, registry.resolveTarget(globalMixFallback = true)?.sessionId)
    }

    @Test
    fun advancedRefreshReplacesOnlyAdvancedSessions() {
        val registry = AudioSessionRegistry("com.slowcore.studio")
        registry.onOpen(10, "com.player.a")
        registry.replaceAdvanced(listOf(AudioSessionInfo(30, "com.player.c", SessionSource.ADVANCED)))
        assertEquals(listOf(10, 30), registry.active().map { it.sessionId })

        registry.replaceAdvanced(emptyList())
        assertEquals(listOf(10), registry.active().map { it.sessionId })
        assertEquals(SessionSource.BROADCAST, registry.active().single().source)
    }

    @Test
    fun parsesRealAndroid15DumpsysPlayersSection() {
        val dumpsys = """
              players:
            (not logged)  AudioPlaybackConfiguration piid:103 deviceId:0 type:android.media.SoundPool u/pid:1000/1544 state:idle attr:AudioAttributes: usage=USAGE_ASSISTANCE_SONIFICATION content=CONTENT_TYPE_SONIFICATION flags=0x800 tags= bundle=null sessionId:0 mutedState:none  FormatInfo{isSpatialized=false, channelMask=0x0, sampleRate=0}
              AudioPlaybackConfiguration piid:647 deviceId:59 type:android.media.AudioTrack u/pid:10177/16225 state:started attr:AudioAttributes: usage=USAGE_MEDIA content=CONTENT_TYPE_MUSIC flags=0xA00 tags= bundle=null sessionId:793 mutedState:none  FormatInfo{isSpatialized=false, channelMask=0x3, sampleRate=48000}
              AudioPlaybackConfiguration piid:650 deviceId:59 type:android.media.AudioTrack u/pid:10200/17000 state:paused attr:AudioAttributes: usage=USAGE_MEDIA content=CONTENT_TYPE_MUSIC flags=0x0 tags= bundle=null sessionId:801 mutedState:none  FormatInfo{isSpatialized=false, channelMask=0x3, sampleRate=48000}
              AudioPlaybackConfiguration piid:660 deviceId:59 type:android.media.AudioTrack u/pid:10300/18000 state:started attr:AudioAttributes: usage=USAGE_MEDIA content=CONTENT_TYPE_MUSIC flags=0x0 tags= bundle=null sessionId:900 mutedState:none  FormatInfo{isSpatialized=false, channelMask=0x3, sampleRate=48000}

              AudioPlaybackConfiguration piid:647 deviceId:59 type:android.media.AudioTrack u/pid:10177/16225 state:started attr:AudioAttributes: usage=USAGE_MEDIA content=CONTENT_TYPE_MUSIC flags=0xA00 tags= bundle=null sessionId:793 mutedState:none  FormatInfo{isSpatialized=false, channelMask=0x3, sampleRate=48000}
        """.trimIndent()

        val entries = DumpsysPlaybackParser.parse(dumpsys)
        assertEquals("linhas repetidas viram uma só", listOf(103, 647, 650, 660), entries.map { it.piid })
        assertEquals(10177, entries[1].uid)
        assertEquals("started", entries[1].state)
        assertEquals("USAGE_MEDIA", entries[1].usage)
        assertEquals(793, entries[1].sessionId)

        // Só música tocando agora, de outro app (o uid 10300 é o próprio SlowCore)
        val active = DumpsysPlaybackParser.activeMediaSessions(entries, ownUid = 10300)
        assertEquals(listOf(793), active.map { it.sessionId })
    }

    @Test
    fun parserIgnoresUnrelatedText() {
        assertTrue(DumpsysPlaybackParser.parse("nada aqui\nplayer piid:639 event:paused").isEmpty())
    }

    /** Leitor que entrega poucos caracteres por vez, como o pipe do `dumpsys`. */
    private class TricklingReader(private val text: String, private val chunk: Int) : java.io.Reader() {
        private var pos = 0
        override fun read(cbuf: CharArray, off: Int, len: Int): Int {
            if (pos >= text.length) return -1
            val n = minOf(len, chunk, text.length - pos)
            text.toCharArray(pos, pos + n).copyInto(cbuf, off)
            pos += n
            return n
        }
        override fun close() = Unit
    }

    @Test
    fun readerKeepsReadingPastFirstChunkUntilPlayersSection() {
        val players = "  AudioPlaybackConfiguration piid:2447 deviceId:3 type:android.media.AudioTrack " +
            "u/pid:10177/15295 state:started attr:AudioAttributes: usage=USAGE_MEDIA content=CONTENT_TYPE_MOVIE sessionId:2273"
        val text = "x".repeat(25_000) + "\n" + players + "\n"
        val read = DumpsysPlaybackParser.readUpTo(TricklingReader(text, 4096), 512_000)
        assertEquals(text, read)
        assertEquals(2273, DumpsysPlaybackParser.parse(read).single().sessionId)
        assertEquals(100, DumpsysPlaybackParser.readUpTo(TricklingReader(text, 4096), 100).length)
    }
}
