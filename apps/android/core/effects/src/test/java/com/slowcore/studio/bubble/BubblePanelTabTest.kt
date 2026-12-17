package com.slowcore.studio.bubble

import org.junit.Assert.assertEquals
import org.junit.Test

// Fica no :core:effects porque BubblePanelTab é interno do módulo (N3.2b)
class BubblePanelTabTest {
    @Test
    fun definesEffectsAndMorePanelTabsInOrder() {
        assertEquals(listOf(BubblePanelTab.EFFECTS, BubblePanelTab.MORE), BubblePanelTab.entries)
    }
}
