package com.tapnap.app

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    private const val FILE = "tapnap"

    const val KEY_HOME = "home_double_tap"
    const val KEY_LOCK_SCREEN = "lock_screen_double_tap"
    const val KEY_STATUS_BAR = "status_bar_in_apps"
    const val KEY_IGNORE_GAMES = "ignore_games"
    const val KEY_EXCLUDED_APPS = "excluded_apps"
    const val KEY_TIMEOUT = "double_tap_ms"
    const val KEY_HAPTICS = "haptics"
    const val KEY_FADE = "fade_before_lock"
    const val KEY_DOUBLE_ACTION = "double_action"
    const val KEY_TRIPLE_ACTION = "triple_action"
    const val KEY_REMIND = "remind_when_off"
    const val KEY_ONBOARDED = "onboarded"
    const val KEY_SUCCESS_COUNT = "success_count"
    const val KEY_REVIEW_ASKED = "review_asked"

    const val MIN_TIMEOUT = 200
    const val MAX_TIMEOUT = 600
    const val TIMEOUT_STEP = 25
    const val DEFAULT_TIMEOUT = 350

    fun of(context: Context): SharedPreferences =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun homeEnabled(context: Context): Boolean = of(context).getBoolean(KEY_HOME, true)

    fun lockScreen(context: Context): Boolean = of(context).getBoolean(KEY_LOCK_SCREEN, true)

    fun statusBar(context: Context): Boolean = of(context).getBoolean(KEY_STATUS_BAR, false)

    fun ignoreGames(context: Context): Boolean = of(context).getBoolean(KEY_IGNORE_GAMES, true)

    fun excludedApps(context: Context): Set<String> =
        of(context).getStringSet(KEY_EXCLUDED_APPS, emptySet()).orEmpty()

    fun setExcluded(context: Context, packageName: String, excluded: Boolean) {
        val now = excludedApps(context).toMutableSet()
        if (excluded) now += packageName else now -= packageName
        of(context).edit().putStringSet(KEY_EXCLUDED_APPS, now).apply()
    }

    fun timeout(context: Context): Long =
        of(context).getInt(KEY_TIMEOUT, DEFAULT_TIMEOUT).toLong()

    fun haptics(context: Context): Boolean = of(context).getBoolean(KEY_HAPTICS, true)

    fun fade(context: Context): Boolean = of(context).getBoolean(KEY_FADE, true)

    fun doubleAction(context: Context): TapAction =
        TapAction.from(of(context).getString(KEY_DOUBLE_ACTION, null), TapAction.LOCK)

    fun tripleAction(context: Context): TapAction =
        TapAction.from(of(context).getString(KEY_TRIPLE_ACTION, null), TapAction.NONE)

    fun remind(context: Context): Boolean = of(context).getBoolean(KEY_REMIND, true)

    fun onboarded(context: Context): Boolean = of(context).getBoolean(KEY_ONBOARDED, false)

    fun recordSuccess(context: Context) {
        val prefs = of(context)
        prefs.edit().putInt(KEY_SUCCESS_COUNT, prefs.getInt(KEY_SUCCESS_COUNT, 0) + 1).apply()
    }
}
