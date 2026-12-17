package com.slowcore.studio.playlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

class ChannelReleasesStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun parsesValidYouTubeRssSkipsShortsAndRecoversFromMalformedXml() {
        val sampleXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns:yt="http://www.youtube.com/xml/schemas/2015" xmlns:media="http://search.yahoo.com/mrss/" xmlns="http://www.w3.org/2005/Atom">
              <yt:channelId>UC_aEa8K-EOJ3D6gOs7HcyNg</yt:channelId>
              <title>Canal Sintético</title>
              <entry>
                <id>yt:video:abc12345678</id>
                <yt:videoId>abc12345678</yt:videoId>
                <yt:channelId>UC_aEa8K-EOJ3D6gOs7HcyNg</yt:channelId>
                <title>Nova Faixa Longa</title>
                <link rel="alternate" href="https://www.youtube.com/watch?v=abc12345678"/>
                <author><name>Canal Sintético</name></author>
                <published>2026-12-12T15:00:00+00:00</published>
                <media:group>
                  <media:thumbnail url="https://i4.ytimg.com/vi/abc12345678/hqdefault.jpg" width="480" height="360"/>
                  <media:description>Faixa completa de demonstração.</media:description>
                </media:group>
              </entry>
              <entry>
                <id>yt:video:short123456</id>
                <yt:videoId>short123456</yt:videoId>
                <yt:channelId>UC_aEa8K-EOJ3D6gOs7HcyNg</yt:channelId>
                <title>Prévia Rápida</title>
                <link rel="alternate" href="https://www.youtube.com/shorts/short123456"/>
                <author><name>Canal Sintético</name></author>
                <published>2026-12-13T10:00:00Z</published>
              </entry>
              <entry>
                <id>yt:video:tagshort123</id>
                <yt:videoId>tagshort123</yt:videoId>
                <yt:channelId>UC_aEa8K-EOJ3D6gOs7HcyNg</yt:channelId>
                <title>Clipe Curto #Shorts</title>
                <link rel="alternate" href="https://www.youtube.com/watch?v=tagshort123"/>
                <author><name>Canal Sintético</name></author>
                <published>2026-12-13T09:00:00Z</published>
              </entry>
            </feed>
        """.trimIndent()

        val items = YouTubeRssReleases.parseRssXml(sampleXml)
        assertEquals(1, items.size)
        val first = items.first()
        assertEquals("abc12345678", first.videoId)
        assertEquals("UC_aEa8K-EOJ3D6gOs7HcyNg", first.channelId)
        assertEquals("Canal Sintético", first.channelName)
        assertEquals("Nova Faixa Longa", first.title)
        assertEquals("https://i4.ytimg.com/vi/abc12345678/hqdefault.jpg", first.thumbnailUrl)
        assertTrue(first.publishedAtMs > 0L)

        // Feed vazio (ex.: canal Topic) e XML inválido ou DOCTYPE retornam vazio com segurança
        assertEquals(emptyList<ChannelReleaseItem>(), YouTubeRssReleases.parseRssXml(""))
        assertEquals(emptyList<ChannelReleaseItem>(), YouTubeRssReleases.parseRssXml("<feed><entry><title>Quebrado"))
        val xxeXml = """<?xml version="1.0"?><!DOCTYPE foo [<!ENTITY xxe "test">]><feed></feed>"""
        assertEquals(emptyList<ChannelReleaseItem>(), YouTubeRssReleases.parseRssXml(xxeXml))
    }

    @Test
    fun extractsAndValidatesChannelIdsFromWatchHtml() {
        val html = """<html><script>var ytInitialPlayerResponse = {"videoDetails":{"channelId":"UC_aEa8K-EOJ3D6gOs7HcyNg"}};</script></html>"""
        assertEquals("UC_aEa8K-EOJ3D6gOs7HcyNg", YouTubeRssReleases.extractChannelIdFromWatchHtml(html))
        assertNull(YouTubeRssReleases.extractChannelIdFromWatchHtml("<html>sem canal aqui</html>"))
        assertEquals("", YouTubeRssReleases.sanitizeChannelId("invalid-id"))
        assertEquals(
            "https://www.youtube.com/feeds/videos.xml?channel_id=UC_aEa8K-EOJ3D6gOs7HcyNg",
            YouTubeRssReleases.feedUrlForChannel("UC_aEa8K-EOJ3D6gOs7HcyNg"),
        )
    }

    @Test
    fun enforces12HourThrottleFiltersDownloadedLimitsPerChannelAndRecoversBackup() {
        val root = tempFolder.newFolder("releases")
        var clock = 1_760_000_000_000L
        val store = ChannelReleasesStore(root) { clock }

        assertTrue(store.shouldRefresh())

        val rawItems = (1..5).map { idx ->
            ChannelReleaseItem(
                videoId = "vid0000000$idx",
                title = "Lançamento $idx",
                channelId = "UC_aEa8K-EOJ3D6gOs7HcyNg",
                channelName = "Canal Demo",
                publishedAtMs = clock - idx * 3_600_000L,
                thumbnailUrl = "https://i.ytimg.com/vi/vid0000000$idx/hqdefault.jpg",
            )
        }

        // vid00000001 já foi baixado -> filtrado; restantes respeitam MAX_PER_CHANNEL = 3
        val saved = store.saveRefreshResult(
            rawItems = rawItems,
            downloadedVideoIds = setOf("vid00000001"),
            channelCount = 1,
            updatedAtMs = clock,
        )
        assertEquals(listOf("vid00000002", "vid00000003", "vid00000004"), saved.items.map { it.videoId })

        // Antes de 12 h não atualiza novamente
        clock += TimeUnit.HOURS.toMillis(6)
        assertFalse(store.shouldRefresh())

        // Depois de 12 h libera atualização
        clock += TimeUnit.HOURS.toMillis(6)
        assertTrue(store.shouldRefresh())

        // keepExistingOnEmpty preserva cache offline se a tentativa seguinte vier sem respostas
        val preserved = store.saveRefreshResult(
            rawItems = emptyList(),
            downloadedVideoIds = setOf("vid00000002"),
            channelCount = 1,
            updatedAtMs = clock,
            keepExistingOnEmpty = true,
        )
        assertEquals(listOf("vid00000003", "vid00000004"), preserved.items.map { it.videoId })

        // Corrompe arquivo principal -> recupera do .bak
        File(root, ChannelReleasesStore.FILE_NAME).writeText("{quebrado")
        val reloaded = ChannelReleasesStore(root) { clock }
        val recovered = reloaded.readSnapshot()
        assertTrue(reloaded.lastRecoveredFromBackup)
        assertEquals(3, recovered.items.size)
    }
}
