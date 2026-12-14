package com.slowcore.studio.playlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class YouTubeSubtitleParserTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun convertsWebVttAndSrtAndDeduplicatesRollingLines() {
        val vtt = """
            WEBVTT
            Kind: captions
            Language: pt

            00:00:05.120 --> 00:00:08.500
            <i>Verso inventado um</i>

            00:00:08.500 --> 00:00:11.000
            <i>Verso inventado um</i>

            00:00:12.000 --> 00:00:15.200
            Refrão sintético de teste &amp; eco
        """.trimIndent()

        val lrcFromVtt = YouTubeSubtitleParser.vttOrSrtToLrc(vtt)
        assertEquals(
            "[00:05.12]Verso inventado um\n[00:12.00]Refrão sintético de teste & eco",
            lrcFromVtt,
        )

        val srt = """
            1
            00:01:02,340 --> 00:01:05,000
            Linha de teste dois

            2
            00:01:06,500 --> 00:01:09,000
            Final imaginário
        """.trimIndent()
        val lrcFromSrt = YouTubeSubtitleParser.vttOrSrtToLrc(srt)
        assertEquals(
            "[01:02.34]Linha de teste dois\n[01:06.50]Final imaginário",
            lrcFromSrt,
        )
    }

    @Test
    fun picksPreferredLanguageSubtitleFileFirst() {
        val dir = tempFolder.newFolder("subs")
        File(dir, "audio.es.vtt").writeText("WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nHola")
        File(dir, "audio.pt-BR.vtt").writeText("WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nOlá")
        File(dir, "audio.en.srt").writeText("1\n00:00:01,000 --> 00:00:02,000\nHello")

        val picked = YouTubeSubtitleParser.pickBestSubtitleFile(dir)
        assertTrue(picked != null)
        assertEquals("audio.pt-BR.vtt", picked!!.name)
    }
}
