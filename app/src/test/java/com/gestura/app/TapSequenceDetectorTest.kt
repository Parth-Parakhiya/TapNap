package com.gestura.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TapSequenceDetectorTest {

    private val timeout = 350L
    private lateinit var detector: TapSequenceDetector

    @Before
    fun setUp() {
        detector = TapSequenceDetector()
    }

    private fun down(at: Long, maxTaps: Int = 2) = detector.onDown(at, timeout, maxTaps)

    // ---- double tap -----------------------------------------------------------

    @Test
    fun twoQuickTapsAreADoubleTap() {
        assertEquals(1, down(1_000))
        assertEquals(2, down(1_200))
    }

    @Test
    fun tapsExactlyAtTheTimeoutStillCount() {
        down(1_000)
        assertEquals(2, down(1_000 + timeout))
    }

    @Test
    fun slowTapsAreNotADoubleTap() {
        down(1_000)
        assertEquals(1, down(1_000 + timeout + 1))
    }

    @Test
    fun aSlowSecondTapBecomesTheNewFirstTap() {
        down(1_000)
        assertEquals(1, down(2_000))
        assertEquals(2, down(2_150))
    }

    @Test
    fun uiActivityBetweenTapsCancels() {
        down(1_000)
        detector.onUiActivity(1_080) // e.g. the first tap opened an app icon
        assertEquals(1, down(1_200))
    }

    @Test
    fun uiActivityBeforeTheFirstTapDoesNotCancel() {
        detector.onUiActivity(900)
        down(1_000)
        assertEquals(2, down(1_200))
    }

    @Test
    fun withTwoTapsMaxAThirdTapStartsANewSequence() {
        down(1_000)
        assertEquals(2, down(1_150))
        assertEquals(1, down(1_300))
        assertEquals(2, down(1_450))
    }

    @Test
    fun resetForgetsThePendingTap() {
        down(1_000)
        detector.reset()
        assertEquals(1, down(1_100))
    }

    @Test
    fun timeGoingBackwardsIsNotADoubleTap() {
        down(1_000)
        assertEquals(1, down(900))
    }

    @Test
    fun quietSinceSeesActivityAfterTheLastTap() {
        down(1_000)
        down(1_200)
        assertTrue(detector.quietSince(1_200))
        detector.onUiActivity(1_260) // second touch turned into a scroll
        assertFalse(detector.quietSince(1_200))
    }

    // ---- triple tap -----------------------------------------------------------

    @Test
    fun threeQuickTapsAreATripleTap() {
        assertEquals(1, down(1_000, maxTaps = 3))
        assertEquals(2, down(1_150, maxTaps = 3))
        assertEquals(3, down(1_300, maxTaps = 3))
    }

    @Test
    fun theTimeoutAppliesBetweenEachPairOfTaps() {
        down(1_000, maxTaps = 3)
        down(1_300, maxTaps = 3)
        // 600 ms after the first tap, but only 300 ms after the second.
        assertEquals(3, down(1_600, maxTaps = 3))
    }

    @Test
    fun aSlowThirdTapStartsOver() {
        down(1_000, maxTaps = 3)
        down(1_150, maxTaps = 3)
        assertEquals(1, down(1_600, maxTaps = 3))
    }

    @Test
    fun uiActivityBeforeTheThirdTapStopsTheSequence() {
        down(1_000, maxTaps = 3)
        down(1_150, maxTaps = 3)
        detector.onUiActivity(1_200)
        assertEquals(1, down(1_300, maxTaps = 3))
    }

    @Test
    fun aFourthTapStartsANewSequence() {
        down(1_000, maxTaps = 3)
        down(1_100, maxTaps = 3)
        down(1_200, maxTaps = 3)
        assertEquals(1, down(1_300, maxTaps = 3))
    }
}
