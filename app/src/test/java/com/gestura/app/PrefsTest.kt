package com.gestura.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which keys are per-phone state (not backed up) vs the user's settings (backed up). */
class PrefsTest {

    @Test
    fun deviceStateStaysOnThisPhone() {
        listOf(
            Prefs.KEY_ONBOARDED, Prefs.KEY_SUCCESS_COUNT, Prefs.KEY_REVIEW_ASKED, Prefs.KEY_EVER_ENABLED,
            "watchdog_last_notified", "watchdog_stopped_since",
            "checks_build", "checks_dismissed_build", "check_home", "check_drawer",
        ).forEach { assertTrue("$it should be device state", Prefs.isStateKey(it)) }
    }

    @Test
    fun userSettingsAreBackedUp() {
        listOf(
            Prefs.KEY_HOME, Prefs.KEY_LOCK_SCREEN, Prefs.KEY_STATUS_BAR, Prefs.KEY_IGNORE_GAMES,
            Prefs.KEY_EXCLUDED_APPS, Prefs.KEY_TIMEOUT, Prefs.KEY_HAPTICS, Prefs.KEY_FADE,
            Prefs.KEY_DOUBLE_ACTION, Prefs.KEY_TRIPLE_ACTION, Prefs.KEY_REMIND,
        ).forEach { assertFalse("$it should be a backed-up setting", Prefs.isStateKey(it)) }
    }

    @Test
    fun islandIsOffAndItsEventsAreOnExceptUnlock() {
        assertFalse(GesturePrefs.defaultOn(GesturePrefs.ISLAND_ON))
        listOf(
            GesturePrefs.ISLAND_LOCK_SCREEN, GesturePrefs.ISLAND_ACTIONS, GesturePrefs.ISLAND_HAPTICS,
            GesturePrefs.ISLAND_EV_CHARGING, GesturePrefs.ISLAND_EV_BATTERY, GesturePrefs.ISLAND_EV_HEADPHONES,
            GesturePrefs.ISLAND_EV_RINGER, GesturePrefs.ISLAND_EV_DND, GesturePrefs.ISLAND_EV_TORCH,
        ).forEach { assertTrue("$it should default on", GesturePrefs.defaultOn(it)) }
        assertFalse(GesturePrefs.defaultOn(GesturePrefs.ISLAND_EV_UNLOCK))
        assertEquals(6, GesturePrefs.defaultInt(GesturePrefs.ISLAND_COLLAPSE_S))
        assertEquals(0, GesturePrefs.defaultInt(GesturePrefs.ISLAND_FIT_X))
        assertTrue(GesturePrefs.isGestureKey(GesturePrefs.ISLAND_SIZE))
    }

    @Test
    fun islandLiveSourcesAndAllPeeksDefaultOn() {
        listOf(
            GesturePrefs.ISLAND_LIVE_MEDIA, GesturePrefs.ISLAND_LIVE_CALLS, GesturePrefs.ISLAND_LIVE_TIMERS,
            GesturePrefs.ISLAND_LIVE_NAV, GesturePrefs.ISLAND_LIVE_UPDATES, GesturePrefs.ISLAND_PEEKS,
            GesturePrefs.ISLAND_KEEP_CHARGING, GesturePrefs.ISLAND_PEEK_ALL,
        ).forEach { assertTrue("$it should default on", GesturePrefs.defaultOn(it)) }
        assertEquals(30, GesturePrefs.defaultInt(GesturePrefs.ISLAND_MEDIA_TIMEOUT_S))
        assertTrue(GesturePrefs.isGestureKey(GesturePrefs.ISLAND_PEEK_EXCLUDED))
    }

    @Test
    fun islandQuietEventsOnNoisyOnesOff() {
        listOf(
            GesturePrefs.ISLAND_EV_AIRPLANE, GesturePrefs.ISLAND_EV_VPN, GesturePrefs.ISLAND_EV_ROTATE,
            GesturePrefs.ISLAND_EV_DARK,
        ).forEach { assertTrue("$it should default on", GesturePrefs.defaultOn(it)) }
        listOf(
            GesturePrefs.ISLAND_EV_WIFI, GesturePrefs.ISLAND_EV_BRIGHTNESS, GesturePrefs.ISLAND_EV_BLUETOOTH,
            GesturePrefs.ISLAND_EV_USB, GesturePrefs.ISLAND_VOLUME, GesturePrefs.ISLAND_REPLY,
        ).forEach { assertFalse("$it should default off", GesturePrefs.defaultOn(it)) }
    }
}
