package com.tapnap.app

import android.content.Context
import android.content.SharedPreferences

/**
 * Two files:
 *  - [of] ("tapnap"): the user's choices. Backed up (data_extraction_rules.xml),
 *    so they come back on a new phone.
 *  - [state] ("tapnap_state"): facts about this install on this phone (setup
 *    done, quick checks, reminder state, rating prompt). Not backed up: on a new
 *    phone the user must go through setup and turn the service on again.
 */
object Prefs {
    private const val FILE = "tapnap"
    private const val STATE_FILE = "tapnap_state"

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

    // Device state, in the state file.
    const val KEY_ONBOARDED = "onboarded"
    const val KEY_SUCCESS_COUNT = "success_count"
    const val KEY_REVIEW_ASKED = "review_asked"
    /** The service has connected at least once on this phone. */
    const val KEY_EVER_ENABLED = "ever_enabled"

    /** Keys that moved from the settings file to the state file (and their prefixes). */
    private val STATE_KEYS = setOf(KEY_ONBOARDED, KEY_SUCCESS_COUNT, KEY_REVIEW_ASKED, "watchdog_last_notified")
    private val STATE_PREFIXES = listOf("check_", "checks_")
    private const val KEY_MIGRATED = "migrated_v1"

    fun isStateKey(key: String): Boolean =
        key in STATE_KEYS || key == KEY_EVER_ENABLED || STATE_PREFIXES.any { key.startsWith(it) } ||
            key.startsWith("watchdog_")

    const val MIN_TIMEOUT = 200
    const val MAX_TIMEOUT = 600
    const val TIMEOUT_STEP = 25
    const val DEFAULT_TIMEOUT = 350

    fun of(context: Context): SharedPreferences =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun state(context: Context): SharedPreferences {
        val state = context.getSharedPreferences(STATE_FILE, Context.MODE_PRIVATE)
        if (!state.getBoolean(KEY_MIGRATED, false)) migrate(of(context), state)
        return state
    }

    /** One-time move of device state out of the backed-up settings file (older versions kept it there). */
    private fun migrate(settings: SharedPreferences, state: SharedPreferences) {
        val toState = state.edit()
        val fromSettings = settings.edit()
        settings.all.filterKeys(::isStateKey).forEach { (key, value) ->
            when (value) {
                is Boolean -> toState.putBoolean(key, value)
                is Int -> toState.putInt(key, value)
                is Long -> toState.putLong(key, value)
                is String -> toState.putString(key, value)
            }
            fromSettings.remove(key)
        }
        toState.putBoolean(KEY_MIGRATED, true).commit()
        fromSettings.apply()
    }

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

    val DOUBLE_TAP = Slot(KEY_DOUBLE_ACTION, ActionChoice.of(TapAction.LOCK))
    val TRIPLE_TAP = Slot(KEY_TRIPLE_ACTION, ActionChoice.NONE)

    fun doubleAction(context: Context): ActionChoice = GesturePrefs.action(context, DOUBLE_TAP)

    fun tripleAction(context: Context): ActionChoice = GesturePrefs.action(context, TRIPLE_TAP)

    fun remind(context: Context): Boolean = of(context).getBoolean(KEY_REMIND, true)

    fun onboarded(context: Context): Boolean = state(context).getBoolean(KEY_ONBOARDED, false)

    fun everEnabled(context: Context): Boolean = state(context).getBoolean(KEY_EVER_ENABLED, false)

    fun recordSuccess(context: Context) {
        val s = state(context)
        s.edit().putInt(KEY_SUCCESS_COUNT, s.getInt(KEY_SUCCESS_COUNT, 0) + 1).apply()
    }
}
