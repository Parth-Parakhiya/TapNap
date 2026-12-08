package com.gestura.app

import com.gestura.app.StripGesture.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StripGestureTest {

    private val slop = 20f

    @Test
    fun stillFingerIsPendingUntilLifted() {
        assertEquals(Kind.PENDING, StripGesture.classify(3f, 4f, slop, ended = false))
        assertEquals(Kind.TAP, StripGesture.classify(3f, 4f, slop, ended = true))
    }

    @Test
    fun downwardDragIsASwipeDown() {
        assertEquals(Kind.SWIPE_DOWN, StripGesture.classify(5f, 60f, slop, ended = false))
    }

    @Test
    fun slightlyDiagonalDownwardDragIsStillASwipeDown() {
        assertEquals(Kind.SWIPE_DOWN, StripGesture.classify(30f, 50f, slop, ended = false))
    }

    @Test
    fun mostlySidewaysDragIsNotASwipeDown() {
        assertEquals(Kind.OTHER, StripGesture.classify(80f, 45f, slop, ended = false))
    }

    @Test
    fun upwardDragIsIgnored() {
        assertEquals(Kind.OTHER, StripGesture.classify(0f, -40f, slop, ended = true))
    }

    @Test
    fun slowPullDownWaitsInsteadOfGivingUp() {
        // Between slop and 2*slop the finger may still become a swipe.
        assertEquals(Kind.PENDING, StripGesture.classify(0f, slop * 1.5f, slop, ended = false))
        assertEquals(Kind.SWIPE_DOWN, StripGesture.classify(0f, slop * 2.5f, slop, ended = false))
    }

    @Test
    fun shortDownwardDragReleasedEarlyIsIgnored() {
        assertEquals(Kind.OTHER, StripGesture.classify(0f, slop * 1.5f, slop, ended = true))
    }

    @Test
    fun sidewaysDragIsRejectedEvenWhileFingerIsDown() {
        assertEquals(Kind.OTHER, StripGesture.classify(slop * 3, slop * 1.5f, slop, ended = false))
    }

    @Test
    fun smallDownwardWobbleIsStillATap() {
        assertEquals(Kind.TAP, StripGesture.classify(0f, slop, slop, ended = true))
    }

    // ---- LauncherGuard's pure rule ---------------------------------------------

    @Test
    fun pixelAppDrawerLooksLikeAnAppGrid() {
        // Measured on a Pixel: GridView 17 rows × 5 cols, 2558 of 2992 px tall.
        assertTrue(LauncherGuard.looksLikeAppGrid(rows = 17, cols = 5, height = 2558, screenHeight = 2992))
    }

    @Test
    fun smallCarouselIsNotAnAppGrid() {
        // Measured on a Pixel: At-a-Glance pager, 1 row × 2 cols, 308 px tall.
        assertFalse(LauncherGuard.looksLikeAppGrid(rows = 1, cols = 2, height = 308, screenHeight = 2992))
    }

    @Test
    fun drawerParkedOffScreenHasNoVisibleSpan() {
        // Nova keeps its closed drawer below the screen.
        assertTrue(LauncherGuard.visibleSpan(top = 2992, bottom = 5984, screen = 2992) == 0)
    }

    @Test
    fun openDrawerIsFullyOnScreen() {
        assertTrue(LauncherGuard.visibleSpan(top = 342, bottom = 2992, screen = 2992) == 2650)
    }

    @Test
    fun halfwayOpenDrawerCountsOnlyTheVisiblePart() {
        assertTrue(LauncherGuard.visibleSpan(top = 1500, bottom = 4492, screen = 2992) == 1492)
    }

    @Test
    fun shortGridIsNotAnAppDrawer() {
        assertFalse(LauncherGuard.looksLikeAppGrid(rows = 6, cols = 5, height = 900, screenHeight = 2992))
    }
}
