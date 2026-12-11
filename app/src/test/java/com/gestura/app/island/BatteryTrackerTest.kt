package com.gestura.app.island

import org.junit.Assert.assertEquals
import org.junit.Test

class BatteryTrackerTest {

    private val t = BatteryTracker()

    @Test
    fun firstReadingIsSilent() {
        assertEquals(emptyList<BatteryEvent>(), t.update(5, false))
    }

    @Test
    fun plugAndUnplug() {
        t.update(50, false)
        assertEquals(listOf(BatteryEvent.Plugged(50)), t.update(50, true))
        assertEquals(listOf(BatteryEvent.Unplugged), t.update(50, false))
    }

    @Test
    fun lowFiresOncePerThreshold() {
        t.update(21, false)
        assertEquals(listOf(BatteryEvent.Low(20)), t.update(20, false))
        assertEquals(emptyList<BatteryEvent>(), t.update(19, false))
        assertEquals(listOf(BatteryEvent.Low(10)), t.update(10, false))
        assertEquals(emptyList<BatteryEvent>(), t.update(9, false))
        t.update(25, true)
        t.update(25, false)
        assertEquals(listOf(BatteryEvent.Low(20)), t.update(20, false))
    }

    @Test
    fun noLowWhileCharging() {
        t.update(21, true)
        assertEquals(emptyList<BatteryEvent>(), t.update(20, true))
        assertEquals(emptyList<BatteryEvent>(), t.update(10, true))
    }

    @Test
    fun resetMakesTheNextReadingSilent() {
        t.update(50, false)
        t.reset()
        assertEquals(emptyList<BatteryEvent>(), t.update(50, true))
    }

    @Test
    fun lastWarningAtFivePercent() {
        val t = BatteryTracker()
        t.update(7, false)
        assertEquals(listOf(BatteryEvent.Low(5)), t.update(5, false))
        assertEquals(emptyList<BatteryEvent>(), t.update(4, false))
    }
}
