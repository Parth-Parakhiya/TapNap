package com.gestura.app.island

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraManager
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DoNotDisturbOff
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Vibration
import com.gestura.app.GesturePrefs
import com.gestura.app.R
import java.util.Locale

/** Colours for the island's accents, close to Material's dark-scheme green and error red. */
private const val GREEN = 0xFF6DD58CL
private const val RED = 0xFFFFB4ABL

/**
 * Listens for the system moments the island shows: charging, low battery, headphones, ring
 * mode, Do Not Disturb, flashlight and unlock. Only runs while the screen is on and the
 * island is on; [stop] unregisters everything.
 */
class IslandEvents(private val context: Context, private val sink: IslandController) {

    private val handler = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val camera = context.getSystemService(CameraManager::class.java)
    private val battery = BatteryTracker()
    private var running = false
    private var audioSince = 0L
    private var charging: IslandContent? = null
    private val torchSeen = mutableSetOf<String>()
    private val system = SystemEvents(context, sink)

    private fun on(key: String) = GesturePrefs.on(context, key)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_BATTERY_CHANGED -> onBattery(intent)
                AudioManager.RINGER_MODE_CHANGED_ACTION -> if (!isInitialStickyBroadcast) onRinger()
                NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED -> onDnd()
            }
        }
    }

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = onDevices(added, true)
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = onDevices(removed, false)
    }

    private val torch = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            // The first call per camera just reports the current state.
            if (torchSeen.add(cameraId)) return
            if (!on(GesturePrefs.ISLAND_EV_TORCH)) return
            sink.postUnlessShowing(
                IslandAlert(
                    "torch",
                    IslandContent(
                        if (enabled) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff,
                        context.getString(if (enabled) R.string.island_torch_on else R.string.island_torch_off),
                    ),
                    1600,
                ),
            )
        }
    }

    fun start() {
        if (running) return
        running = true
        battery.reset()
        torchSeen.clear()
        audioSince = SystemClock.uptimeMillis()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(receiver, filter)
            }
        }
        runCatching { audio.registerAudioDeviceCallback(devices, handler) }
        runCatching { camera.registerTorchCallback(torch, handler) }
        system.start()
    }

    fun stop() {
        if (!running) return
        running = false
        runCatching { context.unregisterReceiver(receiver) }
        runCatching { audio.unregisterAudioDeviceCallback(devices) }
        runCatching { camera.unregisterTorchCallback(torch) }
        system.stop()
    }

    /** Forwarded from the service's ACTION_USER_PRESENT. */
    fun unlocked() {
        if (!running || !on(GesturePrefs.ISLAND_EV_UNLOCK)) return
        sink.post(IslandAlert("unlock", IslandContent(Icons.Rounded.LockOpen, context.getString(R.string.island_unlocked)), 1200))
    }

    private fun onBattery(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        if (level < 0) return
        val pct = level * 100 / scale
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val wanted = on(GesturePrefs.ISLAND_EV_CHARGING)
        for (e in battery.update(pct, plugged, SystemClock.uptimeMillis())) when (e) {
            is BatteryEvent.Plugged -> if (wanted) {
                sink.post(
                    IslandAlert(
                        "charging",
                        IslandContent(Icons.Rounded.BatteryChargingFull, context.getString(R.string.island_charging), "${e.level}%", accent = GREEN),
                        2500,
                    ),
                )
            }
            BatteryEvent.Unplugged -> if (wanted) {
                sink.post(
                    IslandAlert(
                        "charging",
                        IslandContent(Icons.Rounded.BatteryStd, context.getString(R.string.island_not_charging), "$pct%"),
                        2000,
                    ),
                )
            }
            is BatteryEvent.Low -> if (on(GesturePrefs.ISLAND_EV_BATTERY)) {
                sink.post(
                    IslandAlert(
                        "battery",
                        IslandContent(Icons.Rounded.BatteryAlert, context.getString(R.string.island_battery_low), "${e.level}%", accent = RED),
                        3000,
                    ),
                )
            }
        }
        // The live activity follows the plug, including when the screen comes on already charging.
        val content = if (plugged && wanted) chargingContent(pct) else null
        if (content == charging) return
        charging = content
        if (content == null) {
            sink.remove("charging")
        } else {
            sink.upsert(IslandActivity("charging", IslandPriority.CHARGING, SystemClock.uptimeMillis(), content))
        }
    }

    private fun chargingContent(pct: Int): IslandContent {
        val bm = context.getSystemService(BatteryManager::class.java)
        val left = runCatching { bm.computeChargeTimeRemaining() }.getOrDefault(-1L)
        val detail = if (left > 0) {
            context.getString(R.string.island_full_in, duration(left))
        } else {
            context.getString(R.string.island_charging)
        }
        // The expanded card reads watts, volts and temperature itself while it's on screen, so they
        // stay out of the content (which is compared to skip needless updates).
        val live = LiveDetail.Charging(pct, null, null, null, if (left > 0) detail else null)
        return IslandContent(Icons.Rounded.Bolt, "$pct%", detail, progress = pct / 100f, accent = GREEN, live = live)
    }

    private fun duration(ms: Long): String {
        val minutes = ((ms + 59_999) / 60_000).toInt()
        val format = MeasureFormat.getInstance(Locale.getDefault(), MeasureFormat.FormatWidth.SHORT)
        return if (minutes >= 60) {
            format.formatMeasures(Measure(minutes / 60, MeasureUnit.HOUR), Measure(minutes % 60, MeasureUnit.MINUTE))
        } else {
            format.format(Measure(minutes, MeasureUnit.MINUTE))
        }
    }

    private fun onRinger() {
        if (!on(GesturePrefs.ISLAND_EV_RINGER)) return
        val (icon, text, accent) = when (audio.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> Triple(Icons.Rounded.NotificationsOff, R.string.hud_silent, RED)
            AudioManager.RINGER_MODE_VIBRATE -> Triple(Icons.Rounded.Vibration, R.string.hud_vibrate, null)
            else -> Triple(Icons.Rounded.NotificationsActive, R.string.hud_ring, null)
        }
        sink.post(IslandAlert("ringer", IslandContent(icon, context.getString(text), accent = accent), 2000))
    }

    private fun onDnd() {
        if (!on(GesturePrefs.ISLAND_EV_DND)) return
        val nm = context.getSystemService(NotificationManager::class.java)
        val dnd = nm.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL
        sink.post(
            IslandAlert(
                "dnd",
                IslandContent(
                    if (dnd) Icons.Rounded.DoNotDisturbOn else Icons.Rounded.DoNotDisturbOff,
                    context.getString(if (dnd) R.string.hud_dnd_on else R.string.hud_dnd_off),
                ),
                2000,
            ),
        )
    }

    private fun onDevices(list: Array<out AudioDeviceInfo>, connected: Boolean) {
        // Registering replays every device already connected: ignore that first burst.
        if (SystemClock.uptimeMillis() - audioSince < 1000) return
        if (!on(GesturePrefs.ISLAND_EV_HEADPHONES)) return
        // With Bluetooth devices on, those come from there (with their battery) instead.
        val skip = if (system.bluetoothActive()) BLUETOOTH else emptySet()
        val d = list.firstOrNull { it.isSink && it.type in HEADPHONES && it.type !in skip } ?: return
        // Wired headsets often report the phone's own model as their name, so they stay generic.
        val name = d.productName?.toString()?.trim()?.takeIf { it.isNotEmpty() && d.type !in WIRED }
            ?: context.getString(R.string.island_headphones)
        sink.post(
            IslandAlert(
                "headphones",
                IslandContent(
                    Icons.Rounded.Headphones,
                    name,
                    context.getString(if (connected) R.string.island_connected else R.string.island_disconnected),
                ),
                2500,
            ),
        )
    }

    private companion object {
        val WIRED = setOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
        val HEADPHONES = WIRED + setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET,
        )
        val BLUETOOTH = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET)
    }
}
