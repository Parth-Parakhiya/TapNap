package com.gestura.app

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
}
