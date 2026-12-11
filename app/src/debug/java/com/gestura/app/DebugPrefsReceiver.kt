package com.gestura.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.SystemClock
import android.util.Log
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Info
import com.gestura.app.island.IslandAction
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
 *   --ez island_timer true|false        post/remove an ongoing 5-minute count-down notification
 *   --ez island_media true|false        start/stop a fake playing media session ("Test song")
 *   --es island_reply_peek "text"       a notification peek with a Reply button; sent text is logged
 */
class DebugPrefsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        appContext = context.applicationContext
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
        intent.getStringExtra("island_reply_peek")?.let { text ->
            val key = "peek:debug-reply"
            val reply = IslandAction("Reply", null) {
                c?.openReply(key, "Reply") { typed ->
                    Log.d("Gestura", "debug reply sent: $typed")
                    true
                }
            }
            c?.post(IslandAlert(key, IslandContent(Icons.Rounded.Info, text, "Can you reply?", actions = listOf(reply)), 8000, expandable = true))
            Log.d("Gestura", "debug island reply peek (controller=${c != null})")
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
        if (intent.hasExtra("island_timer")) {
            timer(context(), intent.getBooleanExtra("island_timer", false))
            return true
        }
        if (intent.hasExtra("island_media")) {
            media(context(), intent.getBooleanExtra("island_media", false))
            return true
        }
        intent.getStringExtra("island_gesture")?.let { name ->
            IslandGesture.entries.firstOrNull { it.name == name }?.let { c?.debugGesture(it) }
            Log.d("Gestura", "debug island gesture $name (controller=${c != null})")
            return true
        }
        return false
    }

    private var appContext: Context? = null
    private fun context(): Context = appContext!!

    private fun timer(context: Context, on: Boolean) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (!on) {
            nm.cancel(TIMER_ID)
            return
        }
        nm.createNotificationChannel(NotificationChannel("debug_island", "Island tests", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(context, "debug_island")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Tea")
            .setContentText("Timer")
            .setOngoing(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setWhen(System.currentTimeMillis() + 5 * 60_000)
            .setShowWhen(true)
            .build()
        nm.notify(TIMER_ID, n)
    }

    private fun media(context: Context, on: Boolean) {
        session?.release()
        session = null
        if (!on) return
        val s = MediaSession(context, "GesturaIslandTest")
        fun state(playing: Boolean, position: Long) = PlaybackState.Builder()
            .setActions(
                PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                    PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO,
            )
            .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, position, 1f, SystemClock.elapsedRealtime())
            .build()
        s.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, "Test song")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Gestura")
                .putLong(MediaMetadata.METADATA_KEY_DURATION, 200_000)
                .build(),
        )
        s.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = s.setPlaybackState(state(true, s.controller.playbackState?.position ?: 0))
            override fun onPause() {
                val p = s.controller.playbackState
                val pos = p?.let { it.position + ((SystemClock.elapsedRealtime() - it.lastPositionUpdateTime) * it.playbackSpeed).toLong() } ?: 0
                s.setPlaybackState(state(false, pos))
                Log.d("Gestura", "debug media paused")
            }
            override fun onSeekTo(pos: Long) {
                s.setPlaybackState(state(s.controller.playbackState?.state == PlaybackState.STATE_PLAYING, pos))
                Log.d("Gestura", "debug media seek $pos")
            }
        })
        s.setPlaybackState(state(true, 10_000))
        s.isActive = true
        session = s
    }

    companion object {
        private const val TIMER_ID = 4242
        private var session: MediaSession? = null
    }
}
