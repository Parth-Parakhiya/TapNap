package com.gestura.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Info
import com.gestura.app.island.IslandActivity
import com.gestura.app.island.IslandAlert
import com.gestura.app.island.IslandContent
import com.gestura.app.island.IslandController
import com.gestura.app.island.IslandGesture
import com.gestura.app.island.IslandPriority

/**
 * Debug builds only: lets on-device tests change settings from the PC.
 *
 *   adb shell am broadcast -n com.gestura.app/.DebugPrefsReceiver \
 *       --es key triple_action --es value FLASHLIGHT
 *
 * Booleans/ints: pass --ez / --ei instead of the second --es.
 *
 * Island hooks (no key needed), acting on the running service's island:
 *   --es island_alert "text"            post a test alert
 *   --ez island_charging true|false     add/remove a fake charging activity at 57%
 *   --es island_gesture TAP|LONG_PRESS|SWIPE_UP|…   act as if the island was touched
 */
class DebugPrefsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (island(intent)) return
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

    private fun island(intent: Intent): Boolean {
        val c = IslandController.current
        val now = SystemClock.uptimeMillis()
        intent.getStringExtra("island_alert")?.let { text ->
            c?.post(IslandAlert("debug", IslandContent(Icons.Rounded.Info, text), 3000))
            Log.d("Gestura", "debug island alert (controller=${c != null})")
            return true
        }
        if (intent.hasExtra("island_charging")) {
            if (intent.getBooleanExtra("island_charging", false)) {
                c?.upsert(
                    IslandActivity(
                        "charging", IslandPriority.CHARGING, now,
                        IslandContent(Icons.Rounded.Bolt, "57%", detail = null, progress = 0.57f, accent = 0xFF7DDC8BL),
                    ),
                )
            } else {
                c?.remove("charging")
            }
            Log.d("Gestura", "debug island charging (controller=${c != null})")
            return true
        }
        intent.getStringExtra("island_gesture")?.let { name ->
            IslandGesture.entries.firstOrNull { it.name == name }?.let { c?.debugGesture(it) }
            Log.d("Gestura", "debug island gesture $name (controller=${c != null})")
            return true
        }
        return false
    }
}
