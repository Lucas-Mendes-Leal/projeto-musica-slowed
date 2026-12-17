package com.slowcore.nativo.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppTabTest {
    @Test
    fun fourTabsInTheSameOrderAsTheOldApp() {
        // docs/design.md §9.1: Player · Playlists · Estúdio · Online
        assertEquals(listOf("Player", "Playlists", "Estúdio", "Online"), AppTab.entries.map { it.label })
    }

    @Test
    fun everyTabHasTextForTheEmptyScreen() {
        for (tab in AppTab.entries) {
            assertTrue(tab.name, tab.emptyTitle.isNotBlank() && tab.emptyText.isNotBlank())
            // textos curtos para caber em 360dp sem rolar para o lado
            assertTrue(tab.name, tab.label.length <= 10)
        }
    }

    @Test
    fun studioShowsTheGeneratedCatalog() {
        // 19 = Normal + 6 de velocidade + 12 de ambiente (packages/audio-presets)
        assertEquals("19 presets prontos: 6 de velocidade e 12 de ambiente", studioCatalogLine())
    }
}
