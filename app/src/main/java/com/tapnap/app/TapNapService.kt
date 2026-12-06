package com.tapnap.app

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast

/**
 * Double-tap the home screen to lock (or another chosen action), double-tap
 * the lock screen to turn the display off, and optionally triple-tap for a
 * second action.
 *
 * Detection: [TouchWatcher] reports every finger-down while an active surface
 * (home or lock screen) is in front, and [TapSequenceDetector] counts taps.
 * Before acting we wait briefly (longer if a triple tap is possible) and
 * re-check that the touch did not turn into a swipe/click and that nothing
 * that should never trigger (app drawer, recents, PIN/pattern entry) is showing.
 *
 * Locking uses GLOBAL_ACTION_LOCK_SCREEN, which acts like the power button,
 * so fingerprint / face unlock keep working (unlike Device Admin locking).
 */
class TapNapService : AccessibilityService(), SharedPreferences.OnSharedPreferenceChangeListener {

    private enum class Surface { HOME, LOCK_SCREEN }

    private val handler = Handler(Looper.getMainLooper())
    private val detector = TapSequenceDetector()
    private var watcher: TouchWatcher? = null
    private var torch: Torch? = null
    private var surface: Surface? = null
    private var homePackage: String? = null
    private var pendingFire: Runnable? = null

    private lateinit var keyguard: KeyguardManager
    private lateinit var power: PowerManager

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refresh()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        keyguard = getSystemService(KeyguardManager::class.java)
        power = getSystemService(PowerManager::class.java)
        homePackage = resolveHomePackage()
        watcher = TouchWatcher(this) { onTouchDown() }
        torch = runCatching { Torch(this) }.getOrNull()

        Prefs.of(this).registerOnSharedPreferenceChangeListener(this)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenReceiver, filter)
        }

        Watchdog.schedule(this)
        Watchdog.check(this) // clears any "TapNap is off" notification

        log { "service connected, home=$homePackage" }
        refresh()
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) {
        if (key == Prefs.KEY_HOME || key == Prefs.KEY_LOCK_SCREEN) refresh()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        when (event?.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED,
            AccessibilityEvent.TYPE_VIEW_LONG_CLICKED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> markUiActivity(event)

            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                markUiActivity(event)
                refresh()
            }

            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> refresh()
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        tearDown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        tearDown()
        super.onDestroy()
    }

    fun lock(): Boolean {
        buzz()
        return performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
    }

    // ---- tap detection -----------------------------------------------------

    private fun onTouchDown() {
        val now = SystemClock.uptimeMillis()
        val expected = surface ?: return

        val tripleAction = Prefs.tripleAction(this)
        val maxTaps = if (tripleAction == TapAction.NONE) 2 else 3
        val taps = detector.onDown(now, Prefs.timeout(this), maxTaps)

        pendingFire?.let { handler.removeCallbacks(it) }
        pendingFire = null
        if (taps < 2) {
            log { "down on $expected" }
            return
        }

        // With a triple tap configured, a double tap must wait to see whether
        // a third tap follows.
        val waitForMore = taps < maxTaps
        val delay = if (waitForMore) maxOf(Prefs.timeout(this), CONFIRM_DELAY_MS) else CONFIRM_DELAY_MS
        log { "$taps taps on $expected, confirming in ${delay}ms" }

        val fire = Runnable {
            pendingFire = null
            detector.reset()
            val quiet = detector.quietSince(now)
            val still = currentSurface() == expected
            val blocked = isBlocked(expected)
            log { "confirm $taps taps: quiet=$quiet sameSurface=$still blocked=$blocked" }
            if (BuildConfig.DEBUG && DUMP_IDS) log { "visible ids: ${visibleIds()}" }
            if (quiet && still && !blocked) runFor(expected, taps)
        }
        pendingFire = fire
        handler.postDelayed(fire, delay)
    }

    private fun runFor(surface: Surface, taps: Int) {
        val action = when {
            taps >= 3 -> Prefs.tripleAction(this)
            surface == Surface.LOCK_SCREEN -> TapAction.LOCK // display off
            else -> Prefs.doubleAction(this)
        }
        val ok = perform(action)
        log { "run $action -> $ok" }
        if (!ok || taps != 2) return
        QuickChecks.mark(
            this,
            if (surface == Surface.HOME) QuickChecks.Item.HOME else QuickChecks.Item.LOCK_SCREEN,
        )
    }

    private fun perform(action: TapAction): Boolean = when (action) {
        TapAction.NONE -> false
        TapAction.LOCK -> lock()
        TapAction.SCREENSHOT -> performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        TapAction.FLASHLIGHT -> (torch?.toggle() ?: false).also { if (it) buzz() }
        TapAction.NOTIFICATIONS -> buzzThen { performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS) }
        TapAction.QUICK_SETTINGS -> buzzThen { performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS) }
        TapAction.RECENTS -> buzzThen { performGlobalAction(GLOBAL_ACTION_RECENTS) }
        TapAction.POWER_MENU -> buzzThen { performGlobalAction(GLOBAL_ACTION_POWER_DIALOG) }
    }

    private fun markUiActivity(event: AccessibilityEvent) {
        if (event.packageName == packageName || isLockScreenTapEcho(event)) return
        detector.onUiActivity(SystemClock.uptimeMillis())
        if (BuildConfig.DEBUG && surface != null) {
            log {
                "ui activity ${AccessibilityEvent.eventTypeToString(event.eventType)} " +
                    "from ${event.packageName} class=${event.className} " +
                    "id=${event.source?.viewIdResourceName}"
            }
        }
    }

    /**
     * On Pixel, any tap on the lock screen makes SystemUI report a click on its
     * root view and show the fingerprint hint ("alternate bouncer"). Those are
     * echoes of the tap itself, not a swipe or button press, so they must not
     * cancel a double tap. Scrolls and clicks on real controls still do.
     */
    private fun isLockScreenTapEcho(event: AccessibilityEvent): Boolean {
        if (surface != Surface.LOCK_SCREEN || event.packageName != SYSTEM_UI) return false
        val id = event.source?.viewIdResourceName
        return when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED ->
                id == null && event.className == "android.view.ViewGroup"
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ->
                id == "$SYSTEM_UI:id/alternate_bouncer"
            else -> false
        }
    }

    // ---- where are we? -----------------------------------------------------

    private fun refresh() {
        val w = watcher ?: return
        val now = currentSurface()
        if (now != surface) {
            log { "surface $surface -> $now" }
            detector.reset()
            surface = now
        }
        if (now != null) w.show() else w.hide()
    }

    private fun currentSurface(): Surface? {
        if (!power.isInteractive) return null
        val active = windows.firstOrNull { it.isActive }

        if (keyguard.isKeyguardLocked) {
            if (!Prefs.lockScreen(this)) return null
            // An app shown over the lock screen (camera, incoming call, alarm) wins.
            if (active?.type == AccessibilityWindowInfo.TYPE_APPLICATION) return null
            return Surface.LOCK_SCREEN
        }

        if (!Prefs.homeEnabled(this)) return null
        if (active?.type != AccessibilityWindowInfo.TYPE_APPLICATION) return null
        val home = homePackage ?: resolveHomePackage().also { homePackage = it } ?: return null
        return if (active.root?.packageName?.toString() == home) Surface.HOME else null
    }

    /** Things that look like the right surface but must never trigger. */
    private fun isBlocked(surface: Surface): Boolean {
        val ids = when (surface) {
            Surface.HOME -> {
                val home = homePackage ?: return false
                LAUNCHER_BLOCKING_IDS.map { "$home:id/$it" }
            }
            Surface.LOCK_SCREEN -> BOUNCER_IDS.map { "$SYSTEM_UI:id/$it" }
        }
        val root = rootInActiveWindow ?: return false
        val hit = ids.firstOrNull { id ->
            root.findAccessibilityNodeInfosByViewId(id).any { it.isVisibleToUser }
        } ?: return false

        log { "blocked by $hit" }
        if (hit.endsWith(":id/apps_view")) QuickChecks.mark(this, QuickChecks.Item.DRAWER)
        return true
    }

    /** Debug aid: names of visible views in the active window (no text). */
    private fun visibleIds(): Set<String> {
        val out = sortedSetOf<String>()
        fun walk(node: android.view.accessibility.AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 40 || !node.isVisibleToUser) return
            node.viewIdResourceName?.substringAfter(":id/")?.let { out += it }
            for (i in 0 until node.childCount) walk(node.getChild(i), depth + 1)
        }
        walk(rootInActiveWindow, 0)
        return out
    }

    private fun resolveHomePackage(): String? {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
    }

    // ---- misc ---------------------------------------------------------------

    private fun tearDown() {
        if (instance == null) return
        handler.removeCallbacksAndMessages(null)
        Prefs.of(this).unregisterOnSharedPreferenceChangeListener(this)
        runCatching { unregisterReceiver(screenReceiver) }
        watcher?.hide()
        watcher = null
        torch?.release()
        torch = null
        surface = null
        instance = null
    }

    private inline fun buzzThen(action: () -> Boolean): Boolean {
        buzz()
        return action()
    }

    private fun buzz() {
        if (!Prefs.haptics(this)) return
        val vibrator = getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return
        vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
    }

    private inline fun log(message: () -> String) {
        if (BuildConfig.DEBUG) Log.d(TAG, message())
    }

    companion object {
        private const val TAG = "TapNap"
        private const val CONFIRM_DELAY_MS = 150L
        /** Set to true to log visible view names on each confirm (debug builds only). */
        private const val DUMP_IDS = false
        private const val SYSTEM_UI = "com.android.systemui"

        /** Launcher3 / Pixel Launcher views: app drawer and recents. */
        private val LAUNCHER_BLOCKING_IDS = listOf("apps_view", "overview_panel")

        /**
         * SystemUI views over the lock screen that must never trigger:
         * the notification shade / Quick Settings (pulling it down reports no
         * events until it is open, so the swipe looks like a tap) and
         * PIN / pattern / password entry.
         */
        private val BOUNCER_IDS = listOf(
            "quick_settings_container",   // verified on Pixel, Android 17
            "quick_qs_panel",             // verified on Pixel, Android 17
            "keyguard_security_container", // verified on Pixel, Android 17 (all bouncer types)
            "pinEntry",                   // verified on Pixel, Android 17
            "lockPatternView",            // AOSP pattern view
            "passwordEntry",              // AOSP password field
        )

        @Volatile
        var instance: TapNapService? = null
            private set

        /** Locks if the service is on; otherwise tells the user how to turn it on. */
        fun lockOrPrompt(context: Context): Boolean {
            val locked = instance?.lock() ?: false
            if (!locked) {
                Toast.makeText(context, R.string.toast_enable_service, Toast.LENGTH_LONG).show()
            }
            return locked
        }
    }
}
