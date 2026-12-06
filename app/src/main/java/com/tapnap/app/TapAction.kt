package com.tapnap.app

import androidx.annotation.StringRes

/** What a double or triple tap does. */
enum class TapAction(@StringRes val label: Int) {
    NONE(R.string.action_none),
    LOCK(R.string.action_lock),
    SCREENSHOT(R.string.action_screenshot),
    FLASHLIGHT(R.string.action_flashlight),
    NOTIFICATIONS(R.string.action_notifications),
    QUICK_SETTINGS(R.string.action_quick_settings),
    RECENTS(R.string.action_recents),
    POWER_MENU(R.string.action_power_menu);

    companion object {
        val doubleTapChoices = entries.filter { it != NONE }
        val tripleTapChoices = entries.toList()

        fun from(name: String?, default: TapAction): TapAction =
            entries.firstOrNull { it.name == name } ?: default
    }
}
