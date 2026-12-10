package com.gestura.app.island

import org.junit.Assert.assertEquals
import org.junit.Test

class BatteryTrackerTest {

    private val t = BatteryTracker()

    @Test
    fun firstReadingIsSilent() {
        assertEquals(emptyList<BatteryEvent>(), t.update(5, false, 0))
    }

    @Test
    fun plugAndUnplug() {
        t.update(50, false, 0)
        assertEquals(listOf(BatteryEvent.Plugged(50)), t.update(50, true, 1))
        assertEquals(listOf(BatteryEvent.Unplugged), t.update(50, false, 2))
    }

    @Test
    fun lowFiresOncePerThreshold() {
        t.update(21, false, 0)
        assertEquals(listOf(BatteryEvent.Low(20)), t.update(20, false, 1))
        assertEquals(emptyList<BatteryEvent>(), t.update(19, false, 2))
        assertEquals(listOf(BatteryEvent.Low(10)), t.update(10, false, 3))
        assertEquals(emptyList<BatteryEvent>(), t.update(9, false, 4))
        t.update(25, true, 5)
        t.update(25, false, 6)
        assertEquals(listOf(BatteryEvent.Low(20)), t.update(20, false, 7))
    }

    @Test
    fun noLowWhileCharging() {
        t.update(21, true, 0)
        assertEquals(emptyList<BatteryEvent>(), t.update(20, true, 1))
        assertEquals(emptyList<BatteryEvent>(), t.update(10, true, 2))
    }

    @Test
    fun resetMakesTheNextReadingSilent() {
        t.update(50, false, 0)
        t.reset()
        assertEquals(emptyList<BatteryEvent>(), t.update(50, true, 1))
    }

    @Test
    fun lastWarningAtFivePercent() {
        val t = BatteryTracker()
        t.update(7, false, 0)
        assertEquals(listOf(BatteryEvent.Low(5)), t.update(5, false, 1))
        assertEquals(emptyList<BatteryEvent>(), t.update(4, false, 2))
    }
}
