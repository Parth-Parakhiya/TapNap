package com.gestura.app.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class CardMathTest {

    private fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun ch(c: Int) = Triple((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF)
    private fun lightness(c: Int): Float {
        val (r, g, b) = ch(c)
        return (max(r, max(g, b)) + min(r, min(g, b))) / 2f / 255f
    }

    @Test
    fun cardTintIsDarkEnoughForWhiteText() {
        listOf(argb(255, 255, 255), argb(250, 220, 40), argb(0, 0, 0), argb(30, 90, 250)).forEach {
            val l = lightness(cardTint(it))
            assertTrue("lightness $l for ${Integer.toHexString(it)}", l in 0.12f..0.30f)
        }
    }

    @Test
    fun cardTintKeepsTheHue() {
        val (r, g, b) = ch(cardTint(argb(220, 40, 40)))
        assertTrue(r > g + 20 && r > b + 20)
        val (gr, gg, gb) = ch(cardTint(argb(128, 128, 128)))
        assertTrue(kotlin.math.abs(gr - gg) <= 2 && kotlin.math.abs(gg - gb) <= 2)
    }

    @Test
    fun clockCountsUpFromItsBaseAndDownToIt() {
        assertEquals(5_000L, clockMs(base = 10_000, countDown = false, now = 15_000))
        assertEquals(5_000L, clockMs(base = 20_000, countDown = true, now = 15_000))
        assertEquals(0L, clockMs(base = 10_000, countDown = true, now = 15_000))
    }

    @Test
    fun cardsFitTheWindowAndGrowForButtons() {
        val media = IslandContent(null, "Song", live = LiveDetail.Media("Song", "Artist", null, null, true, 0, 1f, 0, 1000, null))
        val plain = IslandContent(null, "Timer", live = LiveDetail.Clock(LiveKind.TIMER, 0, true))
        val withButtons = plain.copy(actions = listOf(IslandAction("Pause", null) {}))
        val all = listOf(media, plain, withButtons, IslandContent(null, "x", live = LiveDetail.Charging(50, 9.0, 4.2, 30.0, null)))
        all.forEach { assertTrue(cardBodyDp(it) <= MAX_CARD_BODY_DP) }
        assertTrue(cardBodyDp(withButtons) > cardBodyDp(plain))
        assertTrue(cardBodyDp(media) > cardBodyDp(plain))
    }

    @Test
    fun barLevelsBounceBetweenAQuarterAndFull() {
        assertEquals(0.25f, barLevel(0, 500), 1e-6f)
        assertEquals(1f, barLevel(500, 500), 1e-6f)
        assertEquals(0.625f, barLevel(250, 500), 1e-6f)
        assertEquals(0.625f, barLevel(750, 500), 1e-6f)
        assertEquals(0.25f, barLevel(1000, 500), 1e-6f)
        assertEquals(4, barLevels(1234).size)
    }
}
