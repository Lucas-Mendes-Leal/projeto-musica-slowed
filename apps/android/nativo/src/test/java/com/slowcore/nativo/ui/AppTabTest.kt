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
    fun theTabsWithAnEmptyScreenHaveItsText() {
        // o Estúdio funciona sem música e a Online abre o site: só estas duas ficam vazias
        for (tab in listOf(AppTab.Player, AppTab.Playlists)) {
            assertTrue(tab.name, tab.emptyTitle.isNotBlank() && tab.emptyText.isNotBlank())
        }
    }

    @Test
    fun theLabelsFitInTheBar() {
        // textos curtos para caber em 360dp sem rolar para o lado
        for (tab in AppTab.entries) assertTrue(tab.name, tab.label.length <= 10)
    }
}
