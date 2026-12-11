package com.gestura.app

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import kotlin.math.roundToInt

/** Who handles a volume key press. */
enum class VolumeRoute {
    /** Android, untouched: calls, ringing, camera shutters, screen off. */
    PASS,
    /** Held back to time a hold; a short press is replayed. */
    HOLD,
    /** Media volume changes without Android's panel; the island shows the level. */
    ISLAND,
}

fun volumeRoute(allowed: Boolean, normalMode: Boolean, holdSet: Boolean, island: Boolean): VolumeRoute = when {
    !allowed || !normalMode -> VolumeRoute.PASS
    holdSet -> VolumeRoute.HOLD
    island -> VolumeRoute.ISLAND
    else -> VolumeRoute.PASS
}

/** The stream index a 0..1 position on the level bar stands for. */
fun volumeIndex(fraction: Float, min: Int, max: Int): Int =
    (min + fraction.coerceIn(0f, 1f) * (max - min)).roundToInt().coerceIn(min, max)

fun volumeFraction(index: Int, min: Int, max: Int): Float =
    if (max <= min) 0f else ((index - min).toFloat() / (max - min)).coerceIn(0f, 1f)

/**
 * Press and hold a volume key for an action (Samsung, Motorola and OnePlus
 * side-key shortcuts). To tell a hold from a press, Gestura has to hold back the
 * key press; a short press is then replayed as a normal volume change with
 * Android's own volume panel, so it looks and feels the same.
 *
 * Keys are left alone (never held back) during calls and ringing, in camera
 * apps (where they take photos), when no hold action is set for that key, and
 * on the lock screen if the user turned that off.
 *
 * With "Volume in the island", presses change media volume without Android's panel and the
 * island shows the level instead ([islandReady] says whether the island can show it right now).
 */
class VolumeKeys(
    private val context: Context,
    private val shouldHandle: () -> Boolean,
    private val onHold: (Slot) -> Unit,
    private val islandReady: () -> Boolean,
    private val showInIsland: () -> Unit,
) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var held: Int? = null
    /** The key stepping the volume in the island. */
    private var stepping: Int? = null

    // A consumed key gets no repeats from Android, so holding it ramps the volume from here.
    private val ramp = object : Runnable {
        override fun run() {
            val key = stepping ?: return
            step(key)
            handler.postDelayed(this, RAMP_EVERY_MS)
        }
    }
    private var fired = false

    private val hold = Runnable {
        val key = held ?: return@Runnable
        fired = true
        onHold(slotFor(key))
    }

    /** Should key events be filtered at all? (Asked when settings change.) */
    fun wanted(): Boolean = holdSet(KeyEvent.KEYCODE_VOLUME_UP) || holdSet(KeyEvent.KEYCODE_VOLUME_DOWN) ||
        (GesturePrefs.on(context, GesturePrefs.ISLAND_ON) && GesturePrefs.on(context, GesturePrefs.ISLAND_VOLUME))

    private fun holdSet(key: Int) =
        GesturePrefs.on(context, GesturePrefs.VOLUME_ON) && !GesturePrefs.action(context, slotFor(key)).isNone

    private fun step(key: Int) {
        runCatching {
            audio.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                if (key == KeyEvent.KEYCODE_VOLUME_UP) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                0,
            )
        }
        showInIsland()
    }

    private fun slotFor(key: Int) =
        if (key == KeyEvent.KEYCODE_VOLUME_UP) GesturePrefs.VOLUME_UP_HOLD else GesturePrefs.VOLUME_DOWN_HOLD

    /** Returns true if the event was consumed. */
    fun onKeyEvent(event: KeyEvent): Boolean {
        val key = event.keyCode
        if (key != KeyEvent.KEYCODE_VOLUME_UP && key != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (held != null) return held == key // repeats of the key we're timing
                if (stepping != null) return true // our own ramp steps while it's held
                if (event.repeatCount > 0) return false
                val route = volumeRoute(
                    allowed = shouldHandle(),
                    normalMode = audio.mode == AudioManager.MODE_NORMAL,
                    holdSet = holdSet(key),
                    island = islandReady(),
                )
                when (route) {
                    VolumeRoute.PASS -> return false
                    VolumeRoute.ISLAND -> {
                        stepping = key
                        step(key)
                        handler.postDelayed(ramp, RAMP_AFTER_MS)
                        return true
                    }
                    VolumeRoute.HOLD -> Unit
                }
                held = key
                fired = false
                handler.postDelayed(hold, GesturePrefs.int(context, GesturePrefs.VOLUME_HOLD_MS).toLong())
                return true
            }
            KeyEvent.ACTION_UP -> {
                if (stepping != null) {
                    if (stepping == key) {
                        stepping = null
                        handler.removeCallbacks(ramp)
                    }
                    return true
                }
                if (held != key) return false
                handler.removeCallbacks(hold)
                held = null
                if (!fired && islandReady()) {
                    step(key)
                } else if (!fired) {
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
        stepping = null
        handler.removeCallbacks(ramp)
    }
}

private const val RAMP_AFTER_MS = 400L
private const val RAMP_EVERY_MS = 80L
