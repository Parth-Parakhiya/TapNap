package com.gestura.app.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandGeometryTest {

    private val hole = Box(492, 30, 588, 126)

    private fun geo(
        cutout: Box? = hole,
        portrait: Boolean = true,
        size: IslandSize = IslandSize.MEDIUM,
        fit: Fit = Fit(0, 0, 0),
    ) = islandGeometry(cutout, portrait, 1080, 130, 3f, size, fit)

    @Test
    fun centresOnPunchHole() {
        val g = geo()
        assertTrue(g.visible)
        assertTrue(g.hasCutout)
        assertEquals(540, g.centerX)
        assertEquals(78, g.centerY)
        assertEquals(96, g.idleWidth)
        assertEquals(96, g.idleHeight)
    }

    @Test
    fun fitNudgesAndGrows() {
        val g = geo(fit = Fit(2, -1, 3))
        assertEquals(546, g.centerX)
        assertEquals(75, g.centerY)
        assertEquals(105, g.idleWidth)
        assertEquals(105, g.idleHeight)
    }

    @Test
    fun noCutoutCentresUnderStatusBar() {
        val g = geo(cutout = null)
        assertTrue(g.visible)
        assertFalse(g.hasCutout)
        assertEquals(540, g.centerX)
        assertEquals(65, g.centerY)
        assertEquals(0, g.idleWidth)
    }

    @Test
    fun landscapeCutoutNotAtTopHides() {
        assertFalse(geo(portrait = false).visible)
    }

    @Test
    fun sizePresetScales() {
        val g = geo(size = IslandSize.LARGE)
        assertEquals(114, g.compactHeight)
        assertEquals(168, g.slot)
        // 380dp would be 1140px: kept 16dp clear of each screen edge instead.
        assertEquals(984, g.maxWidth)
    }

    @Test
    fun compactNeverSmallerThanTheHole() {
        assertEquals(123, geo(size = IslandSize.SMALL, fit = Fit(0, 0, 9)).compactHeight)
    }

    @Test
    fun cornerCameraGetsCentredFloatingPill() {
        // A hole in the top-left corner (some phones, and many foldables' inner screens).
        val g = geo(cutout = Box(60, 30, 150, 120))
        assertTrue(g.visible)
        assertFalse(g.hasCutout)
        assertEquals(540, g.centerX)
        assertEquals(75, g.centerY)
        assertEquals(0, g.idleWidth)
        assertEquals(0, g.idleHeight)
    }

    @Test
    fun slightlyOffCentreCameraIsStillFitted() {
        val g = geo(cutout = Box(552, 30, 648, 126))
        assertTrue(g.hasCutout)
        assertEquals(600, g.centerX)
        assertEquals(96, g.idleWidth)
    }
}
