package com.gestura.app

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent

/**
 * Press and hold a volume key for an action (Samsung, Motorola and OnePlus
 * side-key shortcuts). To tell a hold from a press, Gestura has to hold back the
 * key press; a short press is then replayed as a normal volume change with
 * Android's own volume panel, so it looks and feels the same.
 *
 * Keys are left alone (never held back) during calls and ringing, in camera
 * apps (where they take photos), when no hold action is set for that key, and
 * on the lock screen if the user turned that off.
 */
class VolumeKeys(
    private val context: Context,
    private val shouldHandle: () -> Boolean,
    private val onHold: (Slot) -> Unit,
) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var held: Int? = null
    private var fired = false

    private val hold = Runnable {
        val key = held ?: return@Runnable
        fired = true
        onHold(slotFor(key))
    }

    /** Should key events be filtered at all? (Asked when settings change.) */
    fun wanted(): Boolean = GesturePrefs.on(context, GesturePrefs.VOLUME_ON) &&
        (!GesturePrefs.action(context, GesturePrefs.VOLUME_UP_HOLD).isNone ||
            !GesturePrefs.action(context, GesturePrefs.VOLUME_DOWN_HOLD).isNone)

    private fun slotFor(key: Int) =
        if (key == KeyEvent.KEYCODE_VOLUME_UP) GesturePrefs.VOLUME_UP_HOLD else GesturePrefs.VOLUME_DOWN_HOLD

    /** Returns true if the event was consumed. */
    fun onKeyEvent(event: KeyEvent): Boolean {
        val key = event.keyCode
        if (key != KeyEvent.KEYCODE_VOLUME_UP && key != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (held != null) return held == key // repeats of the key we're timing
                if (event.repeatCount > 0) return false
                if (!shouldHandle() || audio.mode != AudioManager.MODE_NORMAL) return false
                if (GesturePrefs.action(context, slotFor(key)).isNone) return false
                held = key
                fired = false
                handler.postDelayed(hold, GesturePrefs.int(context, GesturePrefs.VOLUME_HOLD_MS).toLong())
                return true
            }
            KeyEvent.ACTION_UP -> {
                if (held != key) return false
                handler.removeCallbacks(hold)
                held = null
                if (!fired) {
                    // A normal press: change the volume exactly as Android would.
                    audio.adjustSuggestedStreamVolume(
                        if (key == KeyEvent.KEYCODE_VOLUME_UP) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                        AudioManager.USE_DEFAULT_STREAM_TYPE,
                        AudioManager.FLAG_SHOW_UI or AudioManager.FLAG_PLAY_SOUND,
                    )
                }
                return true
            }
        }
        return false
    }

    fun cancel() {
        handler.removeCallbacks(hold)
        held = null
    }
}
