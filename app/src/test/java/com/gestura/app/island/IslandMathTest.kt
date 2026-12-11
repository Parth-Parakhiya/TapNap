package com.gestura.app.island

import org.junit.Assert.assertEquals
import org.junit.Test

class IslandMathTest {

    private fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun dominantColourPrefersTheVividAreaOverAWhiteBackground() {
        val px = IntArray(100) { if (it < 70) argb(250, 250, 250) else argb(200, 30, 40) }
        val c = dominantColor(px)
        val r = (c shr 16) and 0xFF
        val g = (c shr 8) and 0xFF
        assert(r > 150 && g < 80) { "expected red, got ${Integer.toHexString(c)}" }
    }

    @Test
    fun dominantColourOfAGreyImageIsThatGrey() {
        val px = IntArray(64) { argb(120, 120, 120) }
        assertEquals(argb(120, 120, 120), dominantColor(px))
    }

    @Test fun dominantColourIgnoresTransparency() =
        assertEquals(argb(10, 200, 10), dominantColor(IntArray(50) { if (it < 40) 0 else argb(10, 200, 10) }))

    @Test fun emptyImageHasNoColour() = assertEquals(null, dominantColorOrNull(IntArray(0)))

    @Test
    fun mediaPositionAdvancesOnlyWhilePlaying() {
        assertEquals(15_000L, mediaPosition(10_000, 1f, 1_000, 6_000, 200_000, playing = true))
        assertEquals(10_000L, mediaPosition(10_000, 1f, 1_000, 6_000, 200_000, playing = false))
        assertEquals(200_000L, mediaPosition(199_000, 1f, 0, 9_000, 200_000, playing = true))
    }

    @Test
    fun chargingWattsFromMicroampsOrMilliamps() {
        assertEquals(9.0, chargingWatts(2_000_000, 4_500), 0.01)
        assertEquals(9.0, chargingWatts(-2_000_000, 4_500), 0.01)
        assertEquals(9.0, chargingWatts(2_000, 4_500), 0.01) // some phones report mA
        assertEquals(0.0, chargingWatts(0, 4_500), 0.01)
    }

    @Test
    fun clockFormat() {
        assertEquals("0:00", formatClock(-5))
        assertEquals("0:33", formatClock(33_400))
        assertEquals("12:05", formatClock(725_000))
        assertEquals("1:00:01", formatClock(3_601_000))
    }

    @Test
    fun usbNamePrefersProductThenMaker() {
        assertEquals("USB Keyboard", usbName(" USB Keyboard ", "Logi"))
        assertEquals("Logi", usbName("  ", "Logi"))
        assertEquals(null, usbName(null, null))
    }
}
