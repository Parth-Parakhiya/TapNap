package com.gestura.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Debug builds only: lets on-device tests change settings from the PC.
 *
 *   adb shell am broadcast -n com.gestura.app/.DebugPrefsReceiver \
 *       --es key triple_action --es value FLASHLIGHT
 *
 * Booleans/ints: pass --ez / --ei instead of the second --es.
 */
class DebugPrefsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra("key") ?: return
        val file = if (Prefs.isStateKey(key)) Prefs.state(context) else Prefs.of(context)
        val edit = file.edit()
        // The test sends --es / --ez / --ei, so the type isn't known up front;
        // untyped Bundle.get is the only way to read it. Debug builds only.
        @Suppress("DEPRECATION")
        val value = intent.extras?.get("value")
        when (value) {
            is String -> edit.putString(key, value)
            is Boolean -> edit.putBoolean(key, value)
            is Int -> edit.putInt(key, value)
            null -> edit.remove(key)
            else -> return
        }
        edit.commit()
        Log.d("Gestura", "debug pref $key=$value")
    }
}
