package com.tapnap.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Debug builds only: lets on-device tests change settings from the PC.
 *
 *   adb shell am broadcast -n com.tapnap.app/.DebugPrefsReceiver \
 *       --es key triple_action --es value FLASHLIGHT
 *
 * Booleans/ints: pass --ez / --ei instead of the second --es.
 */
class DebugPrefsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra("key") ?: return
        val edit = Prefs.of(context).edit()
        when (val value = intent.extras?.get("value")) {
            is String -> edit.putString(key, value)
            is Boolean -> edit.putBoolean(key, value)
            is Int -> edit.putInt(key, value)
            null -> edit.remove(key)
            else -> return
        }
        edit.commit()
        Log.d("TapNap", "debug pref $key=${intent.extras?.get("value")}")
    }
}
