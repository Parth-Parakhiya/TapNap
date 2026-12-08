package com.gestura.app

import android.content.Context
import android.os.Build

/**
 * Gestura relies on internal view names in the Pixel launcher and lock screen
 * (see GesturaService), and Android updates can rename them. So after every
 * install and every Android update, the app shows a short checklist that the
 * service ticks off by itself as each behaviour is seen working:
 *
 *  - HOME:        a double tap on the home screen ran its action
 *  - LOCK_SCREEN: a double tap on the lock screen turned the display off
 *  - DRAWER:      a double tap in the app drawer was correctly ignored
 *
 * Results are stored per Android build fingerprint, so an update resets them.
 */
object QuickChecks {

    enum class Item { HOME, LOCK_SCREEN, DRAWER }

    private const val KEY_BUILD = "checks_build"
    private const val KEY_DISMISSED_BUILD = "checks_dismissed_build"

    private fun key(item: Item) = "check_${item.name.lowercase()}"

    private val build: String get() = Build.FINGERPRINT

    fun mark(context: Context, item: Item) {
        val prefs = Prefs.state(context)
        if (isDone(context, item)) return
        val edit = prefs.edit()
        if (prefs.getString(KEY_BUILD, null) != build) {
            edit.putString(KEY_BUILD, build)
            Item.entries.forEach { edit.putBoolean(key(it), false) }
        }
        edit.putBoolean(key(item), true).apply()
    }

    fun isDone(context: Context, item: Item): Boolean {
        val prefs = Prefs.state(context)
        return prefs.getString(KEY_BUILD, null) == build && prefs.getBoolean(key(item), false)
    }

    fun isDismissed(context: Context): Boolean =
        Prefs.state(context).getString(KEY_DISMISSED_BUILD, null) == build

    fun dismiss(context: Context) {
        Prefs.state(context).edit().putString(KEY_DISMISSED_BUILD, build).apply()
    }
}
