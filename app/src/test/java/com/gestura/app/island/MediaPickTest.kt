package com.gestura.app.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaPickTest {

    @Test fun nothingPlaying() = assertNull(pickMedia(emptyList(), 0, 60_000))

    @Test
    fun playingBeatsANewerPausedSession() =
        assertEquals("a", pickMedia(listOf(MediaCandidate("a", true, 10), MediaCandidate("b", false, 50)), 100, 60_000))

    @Test
    fun newestPlayingWins() =
        assertEquals("b", pickMedia(listOf(MediaCandidate("a", true, 10), MediaCandidate("b", true, 50)), 100, 60_000))

    @Test
    fun pausedStaysUntilTheTimeout() {
        val c = listOf(MediaCandidate("a", false, 1_000))
        assertEquals("a", pickMedia(c, 60_999, 60_000))
        assertNull(pickMedia(c, 61_000, 60_000))
    }

    @Test
    fun peekAgainOnlyForNewContent() {
        assertTrue(peekAgain(previous = null, current = "Sam: hi", onlyAlertOnce = true))
        assertFalse(peekAgain(previous = "Sam: hi", current = "Sam: hi", onlyAlertOnce = false))
        assertFalse(peekAgain(previous = "Sam: hi", current = "Sam: there?", onlyAlertOnce = true))
        assertTrue(peekAgain(previous = "Sam: hi", current = "Sam: there?", onlyAlertOnce = false))
    }
}
