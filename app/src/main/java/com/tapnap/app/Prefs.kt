package com.tapnap.app

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    private const val FILE = "tapnap"

    const val KEY_HOME = "home_double_tap"
    const val KEY_LOCK_SCREEN = "lock_screen_double_tap"
    const val KEY_TIMEOUT = "double_tap_ms"
    const val KEY_HAPTICS = "haptics"
    const val KEY_DOUBLE_ACTION = "double_action"
    const val KEY_TRIPLE_ACTION = "triple_action"
    const val KEY_REMIND = "remind_when_off"

    const val MIN_TIMEOUT = 200
    const val MAX_TIMEOUT = 600
    const val TIMEOUT_STEP = 25
    const val DEFAULT_TIMEOUT = 350

    fun of(context: Context): SharedPreferences =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun homeEnabled(context: Context): Boolean = of(context).getBoolean(KEY_HOME, true)

    fun lockScreen(context: Context): Boolean = of(context).getBoolean(KEY_LOCK_SCREEN, true)

    fun timeout(context: Context): Long =
        of(context).getInt(KEY_TIMEOUT, DEFAULT_TIMEOUT).toLong()

    fun haptics(context: Context): Boolean = of(context).getBoolean(KEY_HAPTICS, true)

    fun doubleAction(context: Context): TapAction =
        TapAction.from(of(context).getString(KEY_DOUBLE_ACTION, null), TapAction.LOCK)

    fun tripleAction(context: Context): TapAction =
        TapAction.from(of(context).getString(KEY_TRIPLE_ACTION, null), TapAction.NONE)

    fun remind(context: Context): Boolean = of(context).getBoolean(KEY_REMIND, true)
}
