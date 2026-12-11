package com.gestura.app.island

import com.gestura.app.GesturePrefs
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventsKeyTest {

    @Test
    fun eventSwitchesAndConfigurationChangesRestartEvents() {
        assertTrue(restartsEvents(null)) // configuration change: dark theme, rotation
        assertTrue(restartsEvents(GesturePrefs.ISLAND_ON))
        assertTrue(restartsEvents(GesturePrefs.ISLAND_EV_WIFI))
        assertTrue(restartsEvents(GesturePrefs.ISLAND_EV_USB))
    }

    @Test
    fun lookAndFeelSettingsDoNot() {
        assertFalse(restartsEvents(GesturePrefs.ISLAND_FIT_X))
        assertFalse(restartsEvents(GesturePrefs.ISLAND_VOLUME))
        assertFalse(restartsEvents(GesturePrefs.ISLAND_WIDGET_ID))
        assertFalse(restartsEvents(GesturePrefs.ISLAND_PEEKS))
    }
}
