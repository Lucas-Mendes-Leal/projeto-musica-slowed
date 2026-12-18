package com.slowcore.nativo.playback

import com.slowcore.core.audio.EngineSettings
import com.slowcore.core.presets.PresetCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * N4.8a: para cada gravação da referência da N1, o app monta para o motor os mesmos ajustes que o motor
 * web usou (`packages/audio-reference/reference/full-settings.tsv`, tirado de `computeGraphParameters`).
 * É o que liga o teste da cadeia inteira no PC (que lê a tabela) ao que o app manda de verdade.
 */
class FullSettingsParityTest {
    private val table = File(System.getProperty("slowcore.fullSettings") ?: "../../../packages/audio-reference/reference/full-settings.tsv")

    private fun engineFor(preset: String, ambiences: List<String>): EngineSettings = when {
        ambiences.isNotEmpty() -> EffectChoice.of(preset, ambiences).also { assertEquals("ambientes de $preset", ambiences, it.ambiences) }.engine
        SpeedChoice.options.any { it.id == preset } -> EffectChoice(preset).engine
        // um ambiente sozinho: o app só toca misturado a uma velocidade, mas o catálogo tem que dar o mesmo
        else -> SpeedChoice.engineFor(PresetCatalog.byId(preset)!!.settings)
    }

    @Test
    fun everyReferenceRenderGetsTheSameSettings() {
        assertTrue("falta a tabela em ${table.absolutePath}", table.exists())
        val lines = table.readLines().filter { it.isNotBlank() }
        val header = lines.first().split('\t')
        fun col(name: String) = header.indexOf(name).also { check(it >= 0) { "coluna $name" } }
        var checked = 0
        for (line in lines.drop(1)) {
            val r = line.split('\t')
            val key = r[col("key")]
            val ambiences = r[col("ambiences")].takeIf { it != "-" }?.split('+').orEmpty()
            val e = engineFor(r[col("preset")], ambiences)
            if (r[col("bypass")] == "1") {
                assertEquals(key, EngineSettings(), e)
            } else {
                fun d(name: String) = r[col(name)].toDouble()
                fun f(name: String) = d(name).toFloat()
                assertTrue(key, e.effectsOn)
                assertEquals("$key velocidade", f("speed"), e.speed)
                assertEquals("$key tom", f("cents"), e.detuneCents)
                assertEquals("$key passa-alta", f("highPassHz"), e.highPassHz)
                assertEquals("$key passa-baixa", f("lowPassHz"), e.lowPassHz)
                assertEquals("$key graves", f("bassDb"), e.bassBoostDb)
                assertEquals("$key médios", f("midDb"), e.midGainDb)
                assertEquals("$key agudos", f("trebleDb"), e.trebleGainDb)
                assertEquals("$key saturação", d("saturation"), e.saturation, 0.0)
                assertEquals("$key sala", r[col("room")], e.reverbRoom)
                assertEquals("$key reverb", d("wet"), e.reverbWet, 0.0)
                assertEquals("$key 8D", r[col("pan8d")] == "1", e.pan8d)
                if (e.pan8d) assertEquals("$key ritmo do 8D", d("pan8dRateHz"), e.pan8dRateHz, 0.0)
                assertEquals("$key wow/flutter", d("wow"), e.wowFlutter, 0.0)
                assertEquals("$key chiado", d("hiss"), e.tapeHiss, 0.0)
                assertEquals("$key chuva", d("rain"), e.rainLevel, 0.0)
                assertEquals("$key tempestade", d("storm"), e.stormLevel, 0.0)
            }
            checked++
        }
        assertEquals(1166, checked)
    }
}
