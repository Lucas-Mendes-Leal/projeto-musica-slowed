package com.slowcore.studio.bubble

import org.junit.Assert.assertTrue
import org.junit.Test

/** Os presets e ambientes que a Bolha e as rádios mandam existem no catálogo do app (lê o arquivo dos assets). */
class WebHandoffCatalogTest {
    @Test
    fun `ambientes da Bolha existem no catalogo e chips de ambiente sao aceitos`() {
        val catalog = com.slowcore.studio.audiofx.PresetCatalog.parse(java.io.File(assetsCatalogPath()).readText())
        val catalogIds = catalog.map { it.id }.toSet()
        listOf("lofi", "underwater", "vintage-radio", "bass-boost", "rain", "storm", "cassette").forEach {
            assertTrue("$it ausente", it in catalogIds)
            assertTrue("$it nao e ambiente", WebHandoffPlanner.isAmbiencePreset(it))
        }
    }

    @Test
    fun `presets da Bolha existem no catalogo oficial`() {
        val catalogIds = com.slowcore.studio.audiofx.PresetCatalog
            .parse(java.io.File(assetsCatalogPath()).readText())
            .map { it.id }
            .toSet()
        WebHandoffPlanner.HANDOFF_PRESETS.forEach { (id, _) -> assertTrue("$id ausente", id in catalogIds) }
    }

    private fun assetsCatalogPath(): String {
        val candidates = listOf("src/main/assets/audio-presets.json", "app/src/main/assets/audio-presets.json")
        return candidates.first { java.io.File(it).exists() }
    }
}
