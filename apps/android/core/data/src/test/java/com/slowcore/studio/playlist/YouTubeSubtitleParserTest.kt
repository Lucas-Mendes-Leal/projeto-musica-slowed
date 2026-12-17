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
    fun removesRollingWindowRepeatsFromAutoCaptions() {
        // Formato das legendas automáticas: cada pedaço repete a linha anterior
        // e há pedaços de 10 ms só com a linha que acabou de ser dita.
        val vtt = listOf(
            "WEBVTT",
            "Kind: captions",
            "Language: pt",
            "",
            "00:00:01.000 --> 00:00:03.000 align:start position:0%",
            " ",
            "primeira<00:00:01.400><c> linha</c><00:00:01.800><c> falsa</c>",
            "",
            "00:00:03.000 --> 00:00:03.010 align:start position:0%",
            "primeira linha falsa",
            " ",
            "",
            "00:00:03.010 --> 00:00:05.000 align:start position:0%",
            "primeira linha falsa",
            "segunda<00:00:03.500><c> frase</c><00:00:04.000><c> inventada</c>",
            "",
            "00:00:05.000 --> 00:00:05.010 align:start position:0%",
            "segunda frase inventada",
            " ",
            "",
            "00:00:05.010 --> 00:00:07.000 align:start position:0%",
            "segunda frase inventada",
            "terceira<c> parte</c>",
        ).joinToString("\n")

        assertEquals(
            "[00:01.00]primeira linha falsa\n" +
                "[00:03.01]segunda frase inventada\n" +
                "[00:05.01]terceira parte",
            YouTubeSubtitleParser.vttOrSrtToLrc(vtt),
        )
    }

    @Test
    fun collapsesKaraokeFramesButKeepsChorusThatReturnsLater() {
        // Legenda karaokê: um pedaço por palavra acesa, com tags cortando palavras
        // e espaços invisíveis; duas cópias por quadro (sombra e cor).
        val frames = listOf(
            "<c.colorA>\u200B</c><c.colorB>re</c><c.colorA>frão de teste aqui</c>",
            "<c.colorA>\u200B</c><c.colorB>refrão</c><c.colorA> de teste aqui</c>",
            "<c.colorB>refrão de</c><c.colorA> teste aqui</c>",
            "<c.colorB>refrão de tes</c><c.colorA>te aqui</c>",
            "<c.colorB>refrão de teste aqui</c>",
        )
        val cues = mutableListOf("WEBVTT", "")
        var ms = 10_000
        for (frame in frames) {
            repeat(2) {
                cues += "${vttTime(ms)} --> ${vttTime(ms + 300)} position:50%"
                cues += frame
                cues += ""
            }
            ms += 300
        }
        cues += "${vttTime(12_000)} --> ${vttTime(14_000)}"
        cues += "verso do meio"
        cues += ""
        cues += "${vttTime(20_000)} --> ${vttTime(21_000)}"
        cues += "<c.colorB>refrão de teste aqui</c>"
        cues += ""

        assertEquals(
            "[00:10.00]refrão de teste aqui\n" +
                "[00:12.00]verso do meio\n" +
                "[00:20.00]refrão de teste aqui",
            YouTubeSubtitleParser.vttOrSrtToLrc(cues.joinToString("\n")),
        )
    }

    @Test
    fun keepsLineThatReallyRepeatsInRollingCaptions() {
        val vtt = listOf(
            "WEBVTT",
            "",
            "00:00:01.000 --> 00:00:02.000",
            "ei ei",
            "",
            "00:00:02.000 --> 00:00:03.000",
            "ei ei",
            "ei ei",
        ).joinToString("\n")

        assertEquals(
            "[00:01.00]ei ei\n[00:02.00]ei ei",
            YouTubeSubtitleParser.vttOrSrtToLrc(vtt),
        )
    }

    @Test
    fun keepsNumericLyricLineAndDropsSrtIndexGluedToNextCue() {
        val srt = listOf(
            "1",
            "00:00:01,000 --> 00:00:02,000",
            "100",
            "",
            "2",
            "00:00:03,000 --> 00:00:04,000",
            "contagem falsa",
            "   ",
            "3",
            "00:00:05,000 --> 00:00:06,000",
            "fim do teste",
        ).joinToString("\n")

        assertEquals(
            "[00:01.00]100\n[00:03.00]contagem falsa\n[00:05.00]fim do teste",
            YouTubeSubtitleParser.vttOrSrtToLrc(srt),
        )
    }

    private fun vttTime(ms: Int): String =
        "%02d:%02d:%02d.%03d".format(ms / 3_600_000, (ms / 60_000) % 60, (ms / 1000) % 60, ms % 1000)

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
