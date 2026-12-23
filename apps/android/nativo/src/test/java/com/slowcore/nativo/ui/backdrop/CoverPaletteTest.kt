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

    /** Um vermelho em muitos tons ganha de um bege num tom só, e o azul que sobra é a segunda cor. */
    @Test
    fun shadesOfTheSameColorCountTogether() {
        val reds = List(40) { (0xFF shl 24) or ((120 + it * 3) shl 16) or (10 + it % 8 * 5 shl 8) or 20 }.map { it to 12 }
        val palette = CoverPalette.of(cover(0xFFC8B8A8.toInt() to 1500, 0xFF2040C0.toInt() to 200, *reds.toTypedArray()))!!
        assertTrue(hsl(palette.accent).h.let { it < 20 || it > 340 })
        assertEquals(228.0, hsl(palette.second).h, 10.0)
    }

    /** Um preto com um resto de roxo não pinta a tela de roxo. */
    @Test
    fun nearlyBlackIsNotAColor() {
        val palette = CoverPalette.of(cover(0xFF05020A.toInt() to 2200, 0xFFE8E020.toInt() to 104))!!
        assertTrue(hsl(palette.base).s < 0.3)
        assertEquals(58.0, hsl(palette.accent).h, 6.0)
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
