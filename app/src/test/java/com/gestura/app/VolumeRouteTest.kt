package com.gestura.app

import org.junit.Assert.assertEquals
import org.junit.Test

class VolumeRouteTest {

    @Test
    fun callsCamerasAndScreenOffKeepAndroidsBehaviour() {
        assertEquals(VolumeRoute.PASS, volumeRoute(allowed = false, normalMode = true, holdSet = true, island = true))
        assertEquals(VolumeRoute.PASS, volumeRoute(allowed = true, normalMode = false, holdSet = true, island = true))
    }

    @Test
    fun holdActionWinsSoAShortPressCanBeReplayed() {
        assertEquals(VolumeRoute.HOLD, volumeRoute(allowed = true, normalMode = true, holdSet = true, island = true))
        assertEquals(VolumeRoute.HOLD, volumeRoute(allowed = true, normalMode = true, holdSet = true, island = false))
    }

    @Test
    fun islandTakesPlainPresses() {
        assertEquals(VolumeRoute.ISLAND, volumeRoute(allowed = true, normalMode = true, holdSet = false, island = true))
        assertEquals(VolumeRoute.PASS, volumeRoute(allowed = true, normalMode = true, holdSet = false, island = false))
    }

    @Test
    fun indexFromFractionRoundsAndClamps() {
        assertEquals(0, volumeIndex(0f, 0, 25))
        assertEquals(25, volumeIndex(1f, 0, 25))
        assertEquals(13, volumeIndex(0.5f, 0, 25))
        assertEquals(1, volumeIndex(-0.3f, 1, 15))
        assertEquals(15, volumeIndex(1.4f, 1, 15))
    }

    @Test
    fun fractionFromIndex() {
        assertEquals(0.5f, volumeFraction(10, 0, 20), 1e-6f)
        assertEquals(0f, volumeFraction(1, 1, 15), 1e-6f)
        assertEquals(0f, volumeFraction(3, 5, 5), 1e-6f)
    }
}
