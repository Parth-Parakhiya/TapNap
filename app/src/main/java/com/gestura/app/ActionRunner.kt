package com.gestura.app

import android.accessibilityservice.AccessibilityService
import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.location.LocationManager
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent

/**
 * Runs a gesture's action. Shared by every gesture so they all behave the
 * same: the same haptic tick, the same pop-up confirmations, the same rules
 * for what may run with the screen off.
 */
class ActionRunner(
    private val service: GesturaService,
    private val torch: () -> Torch?,
    private val hud: () -> Hud?,
    private val keepAwake: () -> KeepAwake?,
) {
    private val audio = service.getSystemService(AudioManager::class.java)
    private val notifications = service.getSystemService(NotificationManager::class.java)
    private val power = service.getSystemService(PowerManager::class.java)

    /**
     * @param anchor where on screen the gesture came from (opens the panel there)
     * @param onResult Android's answer; for a faded lock it arrives after the fade
     */
    fun run(choice: ActionChoice, anchor: PanelAnchor? = null, onResult: (Boolean) -> Unit = {}) {
        val action = choice.action
        if (choice.isNone) return onResult(false)
        val done: (Boolean) -> Unit = { ok ->
            if (BuildConfig.DEBUG) Log.d("Gestura", "action ${choice.encode()} -> $ok")
            onResult(ok)
        }
        if (!power.isInteractive && !action.worksScreenOff) return done(false)
        if (action == TapAction.LOCK) {
            service.lock(done)
            return
        }
        done(perform(choice, anchor))
    }

    private fun perform(choice: ActionChoice, anchor: PanelAnchor?): Boolean = when (choice.action) {
        TapAction.NONE, TapAction.LOCK -> false
        TapAction.SCREENSHOT -> global(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT, buzz = false)
        TapAction.NOTIFICATIONS -> global(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
        TapAction.QUICK_SETTINGS -> global(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
        TapAction.RECENTS -> global(AccessibilityService.GLOBAL_ACTION_RECENTS)
        TapAction.HOME -> global(AccessibilityService.GLOBAL_ACTION_HOME)
        TapAction.BACK -> global(AccessibilityService.GLOBAL_ACTION_BACK)
        TapAction.SPLIT_SCREEN -> global(AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
        TapAction.POWER_MENU -> global(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)
        TapAction.SHORTCUTS_PANEL -> {
            service.buzz()
            service.openPanel(anchor?.side, anchor?.y)
        }
        TapAction.FLASHLIGHT -> flashlight()
        TapAction.CAMERA -> launch(LaunchActivity.WHAT_CAMERA)
        TapAction.ASSISTANT -> launch(LaunchActivity.WHAT_ASSISTANT)
        TapAction.OPEN_APP -> launch(LaunchActivity.WHAT_APP, choice.app)
        TapAction.PLAY_PAUSE -> mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        TapAction.NEXT_TRACK -> mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
        TapAction.PREVIOUS_TRACK -> mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        TapAction.VOLUME_PANEL -> {
            service.buzz()
            audio.adjustSuggestedStreamVolume(
                AudioManager.ADJUST_SAME, AudioManager.USE_DEFAULT_STREAM_TYPE, AudioManager.FLAG_SHOW_UI,
            )
            true
        }
        TapAction.DO_NOT_DISTURB -> toggleDnd()
        TapAction.RING_VIBRATE -> toggleRingVibrate()
        TapAction.AUTO_ROTATE -> toggleRotation()
        TapAction.MUTE_MEDIA -> toggleMuteMedia()
        TapAction.SILENT -> toggleSilent()
        TapAction.KEEP_AWAKE -> toggleKeepAwake()
        TapAction.AUTO_BRIGHTNESS -> toggleAutoBrightness()
        TapAction.BATTERY_SAVER -> openControls(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
        TapAction.WIFI -> openControls(Intent(Settings.Panel.ACTION_WIFI))
        TapAction.BLUETOOTH -> openControls(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        TapAction.INTERNET -> openControls(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY))
        TapAction.LOCATION -> openControls(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
    }

    /** On or off, for the shortcuts panel's pills; null when it has no state to show. */
    fun state(action: TapAction): Boolean? = when (action) {
        TapAction.WIFI -> runCatching { service.getSystemService(WifiManager::class.java).isWifiEnabled }.getOrNull()
        TapAction.BLUETOOTH -> runCatching {
            service.getSystemService(BluetoothManager::class.java).adapter?.isEnabled
        }.getOrNull()
        TapAction.LOCATION -> service.getSystemService(LocationManager::class.java).isLocationEnabled
        TapAction.BATTERY_SAVER -> power.isPowerSaveMode
        TapAction.INTERNET -> null
        else -> if (action.isToggle) isActive(action) else null
    }

    /** Current state of a toggle action. */
    fun isActive(action: TapAction): Boolean = when (action) {
        TapAction.FLASHLIGHT -> torch()?.isOn == true
        TapAction.DO_NOT_DISTURB -> notifications.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL
        TapAction.RING_VIBRATE -> audio.ringerMode == AudioManager.RINGER_MODE_VIBRATE
        TapAction.SILENT -> audio.ringerMode == AudioManager.RINGER_MODE_SILENT
        TapAction.MUTE_MEDIA -> audio.isStreamMute(AudioManager.STREAM_MUSIC)
        TapAction.KEEP_AWAKE -> keepAwake()?.isOn == true
        TapAction.AUTO_BRIGHTNESS -> Settings.System.getInt(
            service.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0,
        ) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        TapAction.AUTO_ROTATE -> Settings.System.getInt(
            service.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0,
        ) == 1
        else -> false
    }

    private fun global(action: Int, buzz: Boolean = true): Boolean {
        if (buzz) service.buzz()
        return service.performGlobalAction(action)
    }

    private fun flashlight(): Boolean {
        val t = torch() ?: return false
        val autoOff = GesturePrefs.int(service, GesturePrefs.TORCH_AUTO_OFF_MIN)
        val turningOn = !t.isOn
        val ok = t.toggle(GesturePrefs.int(service, GesturePrefs.TORCH_LEVEL), autoOff)
        if (ok) {
            service.buzz()
            if (turningOn && autoOff > 0 && power.isInteractive) {
                hud()?.show(TapAction.FLASHLIGHT.icon, service.getString(R.string.hud_flashlight_off_soon, autoOff), key = "torch")
            }
        }
        return ok
    }

    private fun launch(what: String, packageName: String? = null): Boolean {
        if (what == LaunchActivity.WHAT_APP && packageName == null) return false
        service.buzz()
        return runCatching { service.startActivity(LaunchActivity.intent(service, what, packageName)) }.isSuccess
    }

    private fun mediaKey(code: Int): Boolean {
        service.buzz()
        val now = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
        return true
    }

    /** The action needs access the user hasn't granted yet: say so instead of failing silently. */
    private fun needsAccess(): Boolean {
        hud()?.show(TapAction.DO_NOT_DISTURB.icon, service.getString(R.string.hud_needs_access))
        return false
    }

    private fun toggleDnd(): Boolean {
        if (!notifications.isNotificationPolicyAccessGranted) return needsAccess()
        val on = notifications.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL
        notifications.setInterruptionFilter(
            if (on) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_PRIORITY,
        )
        service.buzz()
        if (power.isInteractive) {
            hud()?.show(TapAction.DO_NOT_DISTURB.icon, service.getString(if (on) R.string.hud_dnd_off else R.string.hud_dnd_on), key = "dnd")
        }
        return true
    }

    private fun toggleRingVibrate(): Boolean {
        val toVibrate = audio.ringerMode != AudioManager.RINGER_MODE_VIBRATE
        val ok = runCatching {
            audio.ringerMode = if (toVibrate) AudioManager.RINGER_MODE_VIBRATE else AudioManager.RINGER_MODE_NORMAL
        }.isSuccess
        if (!ok) return needsAccess() // leaving Silent needs Do Not Disturb access
        service.buzz()
        if (power.isInteractive) {
            hud()?.show(TapAction.RING_VIBRATE.icon, service.getString(if (toVibrate) R.string.hud_vibrate else R.string.hud_ring), key = "ringer")
        }
        return true
    }

    private fun toggleRotation(): Boolean {
        if (!Settings.System.canWrite(service)) return needsAccess()
        val on = isActive(TapAction.AUTO_ROTATE)
        val ok = runCatching {
            Settings.System.putInt(service.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (on) 0 else 1)
        }.getOrDefault(false)
        if (ok) {
            service.buzz()
            hud()?.show(TapAction.AUTO_ROTATE.icon, service.getString(if (on) R.string.hud_rotate_off else R.string.hud_rotate_on), key = "rotate")
        }
        return ok
    }

    private fun toggleMuteMedia(): Boolean {
        val muted = audio.isStreamMute(AudioManager.STREAM_MUSIC)
        audio.adjustStreamVolume(
            AudioManager.STREAM_MUSIC, if (muted) AudioManager.ADJUST_UNMUTE else AudioManager.ADJUST_MUTE, 0,
        )
        service.buzz()
        if (power.isInteractive) {
            hud()?.show(TapAction.MUTE_MEDIA.icon, service.getString(if (muted) R.string.hud_media_unmuted else R.string.hud_media_muted))
        }
        return true
    }

    private fun toggleSilent(): Boolean {
        // Android only lets apps with Do Not Disturb access switch Silent on or off.
        if (!notifications.isNotificationPolicyAccessGranted) return needsAccess()
        val toSilent = audio.ringerMode != AudioManager.RINGER_MODE_SILENT
        val ok = runCatching {
            audio.ringerMode = if (toSilent) AudioManager.RINGER_MODE_SILENT else AudioManager.RINGER_MODE_NORMAL
        }.isSuccess
        if (!ok) return needsAccess()
        service.buzz()
        if (power.isInteractive) {
            hud()?.show(TapAction.SILENT.icon, service.getString(if (toSilent) R.string.hud_silent else R.string.hud_ring), key = "ringer")
        }
        return true
    }

    private fun toggleKeepAwake(): Boolean {
        val k = keepAwake() ?: return false
        val on = if (k.isOn) {
            k.turnOff()
            false
        } else {
            if (!k.turnOn()) return false
            true
        }
        service.buzz()
        hud()?.show(TapAction.KEEP_AWAKE.icon, service.getString(if (on) R.string.hud_keep_awake_on else R.string.hud_keep_awake_off))
        return true
    }

    private fun toggleAutoBrightness(): Boolean {
        if (!Settings.System.canWrite(service)) return needsAccess()
        val on = isActive(TapAction.AUTO_BRIGHTNESS)
        val ok = runCatching {
            Settings.System.putInt(
                service.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
                if (on) Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL else Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC,
            )
        }.getOrDefault(false)
        if (ok) {
            service.buzz()
            hud()?.show(
                TapAction.AUTO_BRIGHTNESS.icon,
                service.getString(if (on) R.string.hud_auto_brightness_off else R.string.hud_auto_brightness_on),
            )
        }
        return ok
    }

    /** Apps may not switch Wi-Fi, Bluetooth and the like: open Android's own controls instead. */
    private fun openControls(intent: Intent): Boolean {
        service.buzz()
        return runCatching { service.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    companion object {
        /** Intent for the screen where the user grants an action's special access. */
        fun accessSettings(service: android.content.Context, needs: TapAction.Needs): Intent? = when (needs) {
            TapAction.Needs.NOTHING -> null
            TapAction.Needs.DND_ACCESS -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            TapAction.Needs.WRITE_SETTINGS -> Intent(
                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                android.net.Uri.parse("package:${service.packageName}"),
            )
        }

        fun hasAccess(context: android.content.Context, needs: TapAction.Needs): Boolean = when (needs) {
            TapAction.Needs.NOTHING -> true
            TapAction.Needs.DND_ACCESS ->
                context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
            TapAction.Needs.WRITE_SETTINGS -> Settings.System.canWrite(context)
        }
    }
}
