package com.gestura.app.island

import org.junit.Assert.assertEquals
import org.junit.Test

class IslandGestureTest {

    private fun c(dx: Float, dy: Float, ms: Long, travel: Float) = classify(dx, dy, ms, travel, 24f, 400)

    @Test fun tap() = assertEquals(IslandGesture.TAP, c(2f, 3f, 120, 5f))

    @Test fun longPress() = assertEquals(IslandGesture.LONG_PRESS, c(0f, 0f, 450, 4f))

    @Test fun swipeUp() = assertEquals(IslandGesture.SWIPE_UP, c(5f, -90f, 150, 92f))

    @Test fun swipeDown() = assertEquals(IslandGesture.SWIPE_DOWN, c(-4f, 80f, 150, 81f))

    @Test fun swipeLeftWins() = assertEquals(IslandGesture.SWIPE_LEFT, c(-100f, 30f, 150, 104f))

    @Test fun swipeRight() = assertEquals(IslandGesture.SWIPE_RIGHT, c(100f, -10f, 150, 101f))

    @Test fun wanderIsNone() = assertEquals(IslandGesture.NONE, c(10f, 10f, 200, 60f))
}
