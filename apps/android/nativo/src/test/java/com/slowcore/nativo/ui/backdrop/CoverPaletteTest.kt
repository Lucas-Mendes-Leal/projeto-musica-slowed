package com.slowcore.nativo.ui.backdrop

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverPaletteTest {
    private fun cover(vararg parts: Pair<Int, Int>): IntArray = parts.flatMap { (color, count) -> List(count) { color } }.toIntArray()

    private fun hsl(argb: Int) = Hsl.of((argb shr 16 and 0xFF).toDouble(), (argb shr 8 and 0xFF).toDouble(), (argb and 0xFF).toDouble())

    @Test
    fun darkCoverWithFireGetsAnOrangeAccent() {
        val palette = CoverPalette.of(cover(0xFF101014.toInt() to 2000, 0xFFE8501E.toInt() to 304))!!
        assertEquals(15.0, hsl(palette.accent).h, 6.0)
        assertTrue(hsl(palette.light).l > hsl(palette.accent).l)
    }

    /** O texto do Player é claro: nem uma capa toda branca pode clarear a base. */
    @Test
    fun baseStaysDarkInAnyCover() {
        for (color in listOf(0xFFFFFFFF, 0xFFFFF200, 0xFFFF0000, 0xFF000000, 0xFF80D0FF)) {
            val palette = CoverPalette.of(cover(color.toInt() to 2304))!!
            assertTrue("cor ${color.toString(16)}", hsl(palette.base).l in 0.11..0.33)
        }
    }

    @Test
    fun grayCoverStaysWithoutColor() {
        val palette = CoverPalette.of(cover(0xFF777777.toInt() to 1200, 0xFF222222.toInt() to 1104))!!
        assertEquals(0.0, hsl(palette.accent).s, 0.02)
        assertEquals(0.0, hsl(palette.light).s, 0.02)
    }

    @Test
    fun emptyImageHasNoColors() {
        assertNull(CoverPalette.of(IntArray(2304)))
        assertNull(CoverPalette.of(IntArray(0)))
    }

    @Test
    fun colorsGoAndComeBack() {
        for (color in listOf(0xFF8B5CF6, 0xFF123456, 0xFFE33612, 0xFF10B981)) {
            val back = hsl(color.toInt()).toArgb()
            for (shift in listOf(0, 8, 16)) assertTrue(abs((back shr shift and 0xFF) - (color.toInt() shr shift and 0xFF)) <= 1)
        }
    }
}
