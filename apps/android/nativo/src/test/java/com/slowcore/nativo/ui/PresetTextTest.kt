package com.slowcore.nativo.ui

import com.slowcore.core.presets.PresetCatalog
import com.slowcore.nativo.playback.SpeedChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetTextTest {
    private fun ids(filter: PresetFilter) = PresetCatalog.presets.filter(filter::accepts).map { it.id }

    @Test
    fun filtersSplitTheCatalogAndAlwaysKeepNormal() {
        assertEquals(19, ids(PresetFilter.All).size) // Normal + 6 de velocidade + 12 de ambiente
        val filtered = (PresetFilter.entries - PresetFilter.All).map(::ids)
        assertTrue(filtered.all { SpeedChoice.NORMAL in it })
        // cada preset fica em um filtro só, e nenhum some
        val others = filtered.flatten().filter { it != SpeedChoice.NORMAL }
        assertEquals(others.distinct(), others)
        assertEquals(ids(PresetFilter.All).toSet() - SpeedChoice.NORMAL, others.toSet())
        assertEquals(PresetCatalog.ambiencePresetIds.toSet(), ids(PresetFilter.Ambience).toSet() - SpeedChoice.NORMAL)
    }

    @Test
    fun cardsSayTheSameAsTheOldApp() {
        fun summary(id: String, rate: Double? = null) = PresetText.summary(PresetCatalog.byId(id)!!, rate)
        assertEquals("Som original", summary("normal"))
        assertEquals("0,81x · Grave e seco", summary("daycore"))
        assertEquals("1,15x · Limpo", summary("sped-up"))
        assertEquals("0,95x · Vinil quente", summary("lofi"))
        assertEquals("Chuva · Quarto", summary("rain"))
        assertTrue(summary("slowed-reverb").startsWith("0,85x · "))
        assertTrue("no Automático, a velocidade da música", summary("slowed-reverb", 0.79).startsWith("0,79x · "))
        for (p in PresetCatalog.presets) assertTrue(p.id, PresetText.summary(p).length > 7 && !PresetText.summary(p).endsWith("· "))
    }
}
