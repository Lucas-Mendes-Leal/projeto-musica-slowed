package com.slowcore.studio.playlist

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeMusicLyricsFetcherTest {

    @Test
    fun readsCleanNamesAndLyricsTabFromNextResponse() {
        val next = JSONObject(
            """
            {"contents":{"tabs":[
              {"tabRenderer":{"content":{"playlistPanelRenderer":{"contents":[
                {"playlistPanelVideoRenderer":{"videoId":"outroVideo1","title":{"runs":[{"text":"Outra"}]}}},
                {"playlistPanelVideoRenderer":{"videoId":"abcDEF12345",
                  "title":{"runs":[{"text":"Canção Inventada"}]},
                  "longBylineText":{"runs":[{"text":"Banda Falsa"},{"text":" • "},{"text":"Álbum"}]}}}
              ]}}}},
              {"tabRenderer":{"endpoint":{"browseEndpoint":{"browseId":"FEmusic_qualquer"}}}},
              {"tabRenderer":{"endpoint":{"browseEndpoint":{"browseId":"MPLYt_letra123"}}}}
            ]}}
            """.trimIndent(),
        )
        val info = YouTubeMusicLyricsFetcher.parseNext(next, "abcDEF12345")
        assertEquals("MPLYt_letra123", info.lyricsBrowseId)
        assertEquals("Canção Inventada", info.title)
        assertEquals("Banda Falsa", info.artist)
    }

    @Test
    fun readsLyricsTextAndSourceNoteFromBrowseResponse() {
        val browse = JSONObject(
            """
            {"contents":{"sectionListRenderer":{"contents":[{"musicDescriptionShelfRenderer":{
              "description":{"runs":[{"text":"primeira linha falsa\nsegunda linha falsa"}]},
              "footer":{"runs":[{"text":"Fonte: teste"}]}}}]}}}
            """.trimIndent(),
        )
        val lyrics = YouTubeMusicLyricsFetcher.parseLyricsBrowse(browse)
        assertEquals("primeira linha falsa\nsegunda linha falsa", lyrics?.text)
        assertEquals("Fonte: teste", lyrics?.sourceNote)
        assertNull(YouTubeMusicLyricsFetcher.parseLyricsBrowse(JSONObject("{}")))
    }
}
