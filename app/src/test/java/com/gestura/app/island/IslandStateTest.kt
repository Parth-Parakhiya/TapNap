package com.gestura.app.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandStateTest {

    private fun act(key: String, p: IslandPriority, at: Long) =
        IslandActivity(key, p, at, IslandContent(null, key))

    private fun alert(key: String, text: String = key, ms: Long = 2000) =
        IslandAlert(key, IslandContent(null, text), ms)

    @Test
    fun mainIsHighestPriorityThenNewest() {
        val s = IslandState()
        s.upsert(act("c", IslandPriority.NAVIGATION, 0))
        s.upsert(act("m", IslandPriority.MEDIA, 10))
        assertEquals("c", s.view.main?.key)
        assertEquals("m", s.view.second?.key)
        s.remove("c")
        s.upsert(act("c", IslandPriority.LIVE, 0))
        assertEquals("c", s.view.main?.key)
        s.remove("c")
        s.upsert(act("m2", IslandPriority.MEDIA, 20))
        assertEquals("m2", s.view.main?.key)
        assertEquals("m", s.view.second?.key)
    }

    @Test
    fun swapPinsSecondUntilRemoved() {
        val s = IslandState()
        s.upsert(act("c", IslandPriority.MEDIA, 0))
        s.upsert(act("m", IslandPriority.MEDIA, 10))
        s.swap()
        assertEquals("c", s.view.main?.key)
        assertEquals("m", s.view.second?.key)
        s.remove("m")
        assertEquals("c", s.view.main?.key)
        assertNull(s.view.second)
        s.upsert(act("call", IslandPriority.CALL, 30))
        assertEquals("call", s.view.main?.key)
    }

    @Test
    fun newHigherPriorityBeatsAPin() {
        val s = IslandState()
        s.upsert(act("c", IslandPriority.CHARGING, 0))
        s.upsert(act("m", IslandPriority.MEDIA, 10))
        s.swap()
        s.upsert(act("call", IslandPriority.CALL, 30))
        assertEquals("call", s.view.main?.key)
    }

    @Test
    fun alertShowsThenQueueAdvances() {
        val s = IslandState()
        s.post(alert("a"), 0)
        s.post(alert("b"), 100)
        assertEquals("a", s.view.alert?.key)
        s.tick(2000)
        assertEquals("b", s.view.alert?.key)
        assertEquals(4000L, s.nextDeadline())
        s.tick(4000)
        assertNull(s.view.alert)
        assertNull(s.nextDeadline())
    }

    @Test
    fun sameKeyReplacesInPlace() {
        val s = IslandState()
        s.post(alert("ringer", "Vibrate"), 0)
        s.post(alert("ringer", "Silent"), 300)
        s.post(alert("ringer", "Ring"), 600)
        assertEquals("Ring", s.view.alert?.content?.text)
        assertEquals(2600L, s.nextDeadline())
        s.tick(2600)
        assertNull(s.view.alert)
    }

    @Test
    fun sameKeyReplacesAQueuedAlertInPlace() {
        val s = IslandState()
        s.post(alert("a"), 0)
        s.post(alert("ringer", "Vibrate"), 10)
        s.post(alert("b"), 20)
        s.post(alert("ringer", "Silent"), 30)
        s.tick(2000)
        assertEquals("Silent", s.view.alert?.content?.text)
        s.tick(4000)
        assertEquals("b", s.view.alert?.key)
    }

    @Test
    fun queueKeepsThreeNewest() {
        val s = IslandState()
        listOf("a", "b", "c", "d", "e").forEachIndexed { i, k -> s.post(alert(k), i.toLong()) }
        assertEquals("a", s.view.alert?.key)
        val seen = mutableListOf<String>()
        var t = 2000L
        repeat(4) {
            s.tick(t)
            s.view.alert?.let { seen += it.key }
            t += 2000
        }
        assertEquals(listOf("c", "d", "e"), seen)
    }

    @Test
    fun alertsWaitWhileExpanded() {
        val s = IslandState()
        s.upsert(act("c", IslandPriority.CHARGING, 0))
        s.expand(0)
        assertTrue(s.view.expanded)
        s.post(alert("x"), 100)
        assertNull(s.view.alert)
        s.collapse(500)
        assertEquals("x", s.view.alert?.key)
        assertEquals(2500L, s.nextDeadline())
    }

    @Test
    fun expandPutsTheShowingAlertBackFirstInLine() {
        val s = IslandState()
        s.upsert(act("c", IslandPriority.CHARGING, 0))
        s.post(alert("x"), 0)
        s.post(alert("y"), 0)
        s.expand(100)
        assertNull(s.view.alert)
        s.collapse(200)
        assertEquals("x", s.view.alert?.key)
    }

    @Test
    fun expandAutoCollapses() {
        val s = IslandState(expandTimeoutMs = 6000)
        s.upsert(act("c", IslandPriority.CHARGING, 0))
        s.expand(0)
        s.touch(4000)
        s.tick(9999)
        assertTrue(s.view.expanded)
        s.tick(10000)
        assertFalse(s.view.expanded)
    }

    @Test
    fun expandNeedsSomethingToShow() {
        val s = IslandState()
        s.expand(0)
        assertFalse(s.view.expanded)
        s.post(alert("x"), 0)
        s.expand(0)
        assertFalse(s.view.expanded) // plain alerts don't expand; peeks do
        assertEquals("x", s.view.alert?.key)
    }

    @Test
    fun removingTheLastActivityCollapses() {
        val s = IslandState()
        s.upsert(act("c", IslandPriority.CHARGING, 0))
        s.expand(0)
        s.remove("c")
        assertFalse(s.view.expanded)
        assertNull(s.view.main)
    }

    @Test
    fun screenOffCollapses() {
        val s = IslandState()
        s.upsert(act("c", IslandPriority.CHARGING, 0))
        s.post(alert("x"), 0)
        s.expand(10)
        s.screenOff()
        assertFalse(s.view.expanded)
        assertNull(s.view.alert)
        s.tick(100_000)
        assertNull(s.view.alert) // alerts belong to the moment; they don't replay later
        assertEquals("c", s.view.main?.key)
    }

    @Test
    fun hasSeesShowingAndQueuedAlertsOnly() {
        val s = IslandState()
        s.post(IslandAlert("a", IslandContent(null, "a"), 2000), 0)
        s.post(IslandAlert("b", IslandContent(null, "b"), 2000), 0)
        assertTrue(s.has("a"))
        assertTrue(s.has("b"))
        assertFalse(s.has("c"))
        s.tick(4000)
        assertFalse(s.has("a"))
    }

    private fun peek(key: String, ms: Long = 5000) = IslandAlert(key, IslandContent(null, key), ms, expandable = true)

    @Test
    fun chargingStaysQuietBehindAnythingElse() {
        val s = IslandState()
        s.upsert(act("c", IslandPriority.CHARGING, 0))
        assertEquals("c", s.view.main?.key)
        s.upsert(act("m", IslandPriority.MEDIA, 10))
        assertEquals("m", s.view.main?.key)
        assertNull(s.view.second)
        s.remove("m")
        assertEquals("c", s.view.main?.key)
    }

    @Test
    fun keepChargingOffHidesTheChargingPill() {
        val s = IslandState()
        s.upsert(act("c", IslandPriority.CHARGING, 0))
        s.keepCharging = false
        assertNull(s.view.main)
        s.expand(0)
        assertFalse(s.view.expanded)
        s.keepCharging = true
        assertEquals("c", s.view.main?.key)
    }

    @Test
    fun peekExpandsWithoutAnActivityAndWaitsWhileOpen() {
        val s = IslandState(expandTimeoutMs = 6000)
        s.post(peek("p", ms = 5000), 0)
        s.expand(1000)
        assertTrue(s.view.expanded)
        assertEquals("p", s.view.alert?.key)
        s.tick(5500) // its own time has passed, but it's open
        assertEquals("p", s.view.alert?.key)
        s.tick(7000) // nobody touched it for the expand timeout
        assertFalse(s.view.expanded)
        assertNull(s.view.alert)
    }

    @Test
    fun collapsingAnOpenPeekFinishesIt() {
        val s = IslandState()
        s.upsert(act("m", IslandPriority.MEDIA, 0))
        s.post(peek("p"), 0)
        s.post(alert("next"), 0)
        s.expand(100)
        assertEquals("p", s.view.alert?.key)
        s.collapse(200)
        assertFalse(s.view.expanded)
        assertEquals("next", s.view.alert?.key)
    }

    @Test
    fun removeAlertDropsShowingOrQueued() {
        val s = IslandState()
        s.post(peek("a"), 0)
        s.post(peek("b"), 0)
        s.removeAlert("b", 10)
        assertFalse(s.has("b"))
        s.expand(20)
        s.removeAlert("a", 30)
        assertNull(s.view.alert)
        assertFalse(s.view.expanded)
    }

    @Test
    fun holdOpenKeepsTheCardWhileReplying() {
        val s = IslandState(expandTimeoutMs = 6000)
        s.post(peek("p"), 0)
        s.expand(0)
        s.holdOpen = true
        assertEquals(null, s.nextDeadline())
        s.tick(60_000)
        assertTrue(s.view.expanded)
        s.holdOpen = false
        s.touch(60_000)
        assertEquals(66_000L, s.nextDeadline())
    }

    @Test
    fun expandWithNothingOpensTheWidget() {
        val s = IslandState(expandTimeoutMs = 6000)
        s.expand(0)
        assertFalse(s.view.expanded)
        s.widget = true
        assertTrue(s.view.widget)
        s.expand(0)
        assertTrue(s.view.expanded)
        assertTrue(s.view.widgetOpen)
        s.tick(6000)
        assertFalse(s.view.expanded)
        assertFalse(s.view.widgetOpen)
    }

    @Test
    fun widgetCardStaysWhenActivitiesComeAndGo() {
        val s = IslandState(expandTimeoutMs = 6000)
        s.widget = true
        s.expand(0)
        s.upsert(act("m", IslandPriority.MEDIA, 1))
        assertTrue(s.view.widgetOpen)
        s.remove("m")
        assertTrue(s.view.expanded)
        assertTrue(s.view.widgetOpen)
    }

    @Test
    fun expandWithAnActivityOpensItsCardNotTheWidget() {
        val s = IslandState(expandTimeoutMs = 6000)
        s.widget = true
        s.upsert(act("m", IslandPriority.MEDIA, 0))
        s.expand(0)
        assertTrue(s.view.expanded)
        assertFalse(s.view.widgetOpen)
    }

    @Test
    fun removingTheWidgetClosesItsCard() {
        val s = IslandState(expandTimeoutMs = 6000)
        s.widget = true
        s.expand(0)
        s.widget = false
        assertFalse(s.view.expanded)
        assertFalse(s.view.widgetOpen)
    }
}
