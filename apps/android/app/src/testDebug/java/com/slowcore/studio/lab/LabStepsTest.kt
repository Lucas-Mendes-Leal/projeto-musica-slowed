package com.slowcore.studio.lab

import com.slowcore.studio.audiofx.PresetCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LabStepsTest {
    private val catalog = PresetCatalog.parse(File("src/main/assets/${PresetCatalog.ASSET_NAME}").readText())

    @Test
    fun `le presets e numeros`() {
        val steps = LabSteps.parse("normal:5, nightcore:8,-3:6,20:2", catalog)
        assertEquals(listOf("normal", "nightcore", "-3", "20"), steps.map { it.label })
        assertEquals(0f, steps[0].semitones, 0f)
        assertEquals(4.27f, steps[1].semitones, 0.01f)
        assertEquals(-3f, steps[2].semitones, 0f)
        assertEquals(12f, steps[3].semitones, 0f) // limitado
        assertEquals(21, LabSteps.totalSeconds(steps))
    }

    @Test
    fun `passo de cada segundo`() {
        val steps = LabSteps.parse("normal:2,nightcore:3", catalog)
        assertSame(steps[0], LabSteps.stepAt(steps, 0))
        assertSame(steps[0], LabSteps.stepAt(steps, 1))
        assertSame(steps[1], LabSteps.stepAt(steps, 2))
        assertSame(steps[1], LabSteps.stepAt(steps, 99))
        assertNull(LabSteps.stepAt(emptyList(), 0))
        assertTrue(LabSteps.parse(null, catalog).isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `preset desconhecido`() {
        LabSteps.parse("inventado:3", catalog)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `segundos invalidos`() {
        LabSteps.parse("normal:0", catalog)
    }
}
