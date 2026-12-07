package com.tapnap.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast

/**
 * Double-tap the home screen to lock (or another chosen action), double-tap
 * the lock screen to turn the display off, double-tap the status bar inside
 * apps, and optionally triple-tap for a second action.
 *
 * Home and lock screen: [TouchWatcher] reports every finger-down and
 * [screenTaps] counts them. Before acting we wait briefly (longer if a triple
 * tap is possible) and re-check that the touch did not turn into a
 * swipe/click and that nothing that must never trigger is showing (app
 * drawer, recents, notification shade, PIN entry).
 *
 * Inside apps: [StatusBarStrip] sits over the status bar and classifies its
 * own touches, so app activity can't interfere. Single taps are passed
 * through to whatever is underneath (e.g. the ongoing-call chip), and a
 * downward swipe opens the shade as usual.
 *
 * Locking uses GLOBAL_ACTION_LOCK_SCREEN, which acts like the power button,
 * so fingerprint / face unlock keep working (unlike Device Admin locking).
 */
class TapNapService : AccessibilityService(), SharedPreferences.OnSharedPreferenceChangeListener {

    private enum class Surface { HOME, LOCK_SCREEN, APP }

    private val handler = Handler(Looper.getMainLooper())
    private val screenTaps = TapSequenceDetector()
    private val stripTaps = TapSequenceDetector()

    private var watcher: TouchWatcher? = null
    private var strip: StatusBarStrip? = null
    private var fade: FadeOverlay? = null
    private var torch: Torch? = null

    private var surface: Surface? = null
    private var statusBarHeight = 0
    private var homePackage: String? = null
    private var pending: Runnable? = null
    private var stripSuppressedUntil = 0L
    private val gameCache = HashMap<String, Boolean>()

    private lateinit var keyguard: KeyguardManager
    private lateinit var power: PowerManager

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) fade?.hide()
            refresh()
        }
    }

    /** A launcher or game was installed/removed: forget what we cached about apps. */
    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            homeCandidatesCache = null
            gameCache.clear()
            notHomeMemo = null
            homePackage = resolveHomePackage()
            refresh()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        tornDown = false
        instance = this
        Prefs.state(this).edit().putBoolean(Prefs.KEY_EVER_ENABLED, true).apply()
        keyguard = getSystemService(KeyguardManager::class.java)
        power = getSystemService(PowerManager::class.java)
        homePackage = resolveHomePackage()
        watcher = TouchWatcher(this) { onScreenTouchDown() }
        strip = StatusBarStrip(this, ::onStripTap, ::onStripSwipeDown)
        fade = FadeOverlay(this)
        torch = runCatching { Torch(this) }.getOrNull()

        Prefs.of(this).registerOnSharedPreferenceChangeListener(this)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        val packages = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenReceiver, filter, RECEIVER_NOT_EXPORTED)
            registerReceiver(packageReceiver, packages, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenReceiver, filter)
            registerReceiver(packageReceiver, packages)
        }

        Watchdog.schedule(this)
        Watchdog.check(this) // clears any "TapNap is off" notification

        log { "service connected, home=$homePackage" }
        refresh()
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) {
        when (key) {
            Prefs.KEY_HOME, Prefs.KEY_LOCK_SCREEN, Prefs.KEY_STATUS_BAR,
            Prefs.KEY_IGNORE_GAMES, Prefs.KEY_EXCLUDED_APPS -> refresh()
        }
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

    /**
     * Locks like the power button, with the optional fade. Returns whether the
     * lock was started; [onLocked] receives Android's actual result, which with
     * the fade on arrives a moment later.
     */
    fun lock(onLocked: (Boolean) -> Unit = {}): Boolean {
        buzz()
        val doLock = { onLocked(performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)) }
        val overlay = fade
        if (overlay != null && Prefs.fade(this) && runCatching { overlay.play(doLock) }.getOrDefault(false)) {
            return true
        }
        val ok = performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        onLocked(ok)
        return ok
    }

    // ---- home & lock screen taps ---------------------------------------------

    private fun onScreenTouchDown() {
        val now = SystemClock.uptimeMillis()
        val expected = surface?.takeIf { it != Surface.APP } ?: return

        val maxTaps = maxTaps()
        val taps = screenTaps.onDown(now, Prefs.timeout(this), maxTaps)
        if (BuildConfig.DEBUG && Prefs.of(this).getBoolean("debug_dump_down", false)) {
            log { "ids at down: ${visibleIds()}" }
        }

        cancelPending()
        if (taps < 2) {
            // A first tap that closes an open folder is "using the launcher",
            // not tapping empty space, so it can't begin a double tap.
            if (expected == Surface.HOME && folderOpen()) {
                screenTaps.onUiActivity(now)
                log { "down on HOME closes a folder; ignoring" }
                return
            }
            // Same on the lock screen: a first tap on an open shade, Quick
            // Settings or PIN pad collapses or uses it (Android 15 collapses the
            // shade on a tap), so judge the screen as it was when tapped.
            if (expected == Surface.LOCK_SCREEN) {
                val covering = blockReason(Surface.LOCK_SCREEN)
                if (covering != null) {
                    screenTaps.onUiActivity(now)
                    log { "down on LOCK_SCREEN over $covering; ignoring" }
                    return
                }
            }
            log { "down on $expected" }
            return
        }

        // With a triple tap configured, a double tap must wait to see whether
        // a third tap follows.
        val delay = if (taps < maxTaps) maxOf(Prefs.timeout(this), CONFIRM_DELAY_MS) else CONFIRM_DELAY_MS
        log { "$taps taps on $expected, confirming in ${delay}ms" }

        schedule(delay) {
            screenTaps.reset()
            val quiet = screenTaps.quietSince(now)
            val still = currentSurface() == expected
            val blocked = blockReason(expected)
            log { "confirm $taps taps: quiet=$quiet sameSurface=$still blocked=$blocked" }
            if (BuildConfig.DEBUG && Prefs.of(this).getBoolean("debug_dump", false)) {
                log { "visible ids: ${visibleIds()}" }
            }
            if (blocked != null && (blocked.endsWith(":id/apps_view") || blocked == LauncherGuard.APP_GRID)) {
                QuickChecks.mark(this, QuickChecks.Item.DRAWER)
            }
            if (quiet && still && blocked == null) runFor(expected, taps)
        }
    }

    private fun markUiActivity(event: AccessibilityEvent) {
        if (event.packageName == packageName || isLockScreenTapEcho(event)) return
        screenTaps.onUiActivity(SystemClock.uptimeMillis())
        if (BuildConfig.DEBUG && (surface == Surface.HOME || surface == Surface.LOCK_SCREEN)) {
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

    // ---- status bar taps inside apps -------------------------------------------

    private fun onStripTap(x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        val maxTaps = maxTaps()
        val taps = stripTaps.onDown(now, Prefs.timeout(this), maxTaps)
        cancelPending()
        log { "status bar tap $taps" }

        if (taps >= maxTaps) {
            stripTaps.reset()
            if (currentSurface() == Surface.APP) runFor(Surface.APP, taps)
            return
        }
        // Wait to see whether more taps follow. A lone tap goes through to
        // whatever is under the status bar (e.g. the ongoing-call chip).
        schedule(Prefs.timeout(this)) {
            stripTaps.reset()
            if (currentSurface() != Surface.APP) return@schedule
            if (taps == 1) passThroughTap(x, y) else runFor(Surface.APP, taps)
        }
    }

    private fun onStripSwipeDown(twoFingers: Boolean) {
        cancelPending()
        stripTaps.reset()
        performGlobalAction(
            if (twoFingers) GLOBAL_ACTION_QUICK_SETTINGS else GLOBAL_ACTION_NOTIFICATIONS
        )
    }

    private fun passThroughTap(x: Float, y: Float) {
        val s = strip ?: return
        stripSuppressedUntil = SystemClock.uptimeMillis() + PASS_THROUGH_MS
        s.hide()
        handler.postDelayed(Runnable {
            // The app may have changed in the meantime; never tap into another screen.
            if (currentSurface() != Surface.APP) {
                restoreStrip()
                return@Runnable
            }
            val path = Path().apply { moveTo(x, y) }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 40))
                .build()
            val restore = object : GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) = restoreStrip()
                override fun onCancelled(g: GestureDescription?) = restoreStrip()
            }
            if (!dispatchGesture(gesture, restore, handler)) restoreStrip()
        }, 40)
    }

    private fun restoreStrip() {
        handler.postDelayed({
            stripSuppressedUntil = 0L
            refresh()
        }, 60)
    }

    // ---- running actions -------------------------------------------------------

    private fun runFor(surface: Surface, taps: Int) {
        val action = when {
            taps >= 3 -> Prefs.tripleAction(this)
            surface == Surface.LOCK_SCREEN -> TapAction.LOCK // display off
            else -> Prefs.doubleAction(this)
        }
        // Count a success only once the action really happened (a faded lock
        // reports its result after the fade).
        val onResult = { ok: Boolean ->
            log { "run $action on $surface -> $ok" }
            if (ok) {
                Prefs.recordSuccess(this)
                if (taps == 2) {
                    when (surface) {
                        Surface.HOME -> QuickChecks.mark(this, QuickChecks.Item.HOME)
                        Surface.LOCK_SCREEN -> QuickChecks.mark(this, QuickChecks.Item.LOCK_SCREEN)
                        Surface.APP -> Unit
                    }
                }
            }
        }
        if (action == TapAction.LOCK) {
            lock(onResult) // reports through onResult in every case
        } else {
            onResult(perform(action))
        }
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

    private fun maxTaps() = if (Prefs.tripleAction(this) == TapAction.NONE) 2 else 3

    private fun schedule(delayMs: Long, block: () -> Unit) {
        val r = Runnable {
            pending = null
            block()
        }
        pending = r
        handler.postDelayed(r, delayMs)
    }

    private fun cancelPending() {
        pending?.let { handler.removeCallbacks(it) }
        pending = null
    }

    // ---- where are we? ---------------------------------------------------------

    private fun refresh() {
        val now = currentSurface()
        if (now != surface) {
            log { "surface $surface -> $now" }
            // A pending action or status-bar pass-through belongs to the old
            // surface; never let it fire on the new one.
            cancelPending()
            screenTaps.reset()
            stripTaps.reset()
            surface = now
        }
        when (now) {
            Surface.HOME, Surface.LOCK_SCREEN -> watcher?.show()
            else -> watcher?.hide()
        }
        if (now == Surface.APP && SystemClock.uptimeMillis() >= stripSuppressedUntil) {
            strip?.show(statusBarHeight)
        } else if (now != Surface.APP) {
            strip?.hide()
        }
    }

    private fun currentSurface(): Surface? {
        if (!power.isInteractive) return null
        val all = windows
        val active = all.firstOrNull { it.isActive }

        if (keyguard.isKeyguardLocked) {
            if (!Prefs.lockScreen(this)) return null
            // An app shown over the lock screen (camera, incoming call, alarm) wins.
            if (active?.type == AccessibilityWindowInfo.TYPE_APPLICATION) return null
            return Surface.LOCK_SCREEN
        }

        if (active?.type != AccessibilityWindowInfo.TYPE_APPLICATION) return null
        val pkg = active.root?.packageName?.toString() ?: return null
        if (pkg != lastForeground) {
            lastForeground = pkg
            notHomeMemo = null // a new app in front: re-check it once
        }
        if (isHomeApp(pkg)) return if (Prefs.homeEnabled(this)) Surface.HOME else null

        if (!Prefs.statusBar(this) || isExcluded(pkg)) return null
        statusBarHeight = visibleStatusBarHeight(all)
        return if (statusBarHeight > 0) Surface.APP else null
    }

    /** Height of the status bar if it's on screen (hidden in full-screen video, games, …). */
    private fun visibleStatusBarHeight(all: List<AccessibilityWindowInfo>): Int {
        val screen = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        val bounds = Rect()
        return all.firstNotNullOfOrNull { w ->
            if (w.type != AccessibilityWindowInfo.TYPE_SYSTEM) return@firstNotNullOfOrNull null
            w.getBoundsInScreen(bounds)
            val isStatusBar = bounds.top == 0 && bounds.left == 0 &&
                bounds.width() >= screen.width() * 0.9 &&
                bounds.height() in 1..(screen.height() / 8)
            if (isStatusBar) bounds.height() else null
        } ?: 0
    }

    private fun isExcluded(pkg: String): Boolean {
        if (pkg == packageName) return false
        if (pkg in Prefs.excludedApps(this)) return true
        if (!Prefs.ignoreGames(this)) return false
        return gameCache.getOrPut(pkg) { InstalledApps.isGame(this, pkg) }
    }

    private fun folderOpen(): Boolean {
        val root = rootInActiveWindow ?: return false
        val home = homePackage ?: return false
        return LauncherGuard.hasOverlayClosedByTap(root, home)
    }

    /** Things that look like the right surface but must never trigger. */
    private fun blockReason(surface: Surface): String? {
        val root = rootInActiveWindow ?: return null
        val reason = when (surface) {
            Surface.HOME -> {
                val home = homePackage ?: return null
                // Keyboard up on the home screen = searching (any launcher).
                if (windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }) {
                    log { "blocked by keyboard" }
                    return "keyboard"
                }
                val height = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds.height()
                // Debug builds can skip the known names to exercise the generic fallback.
                val genericOnly = BuildConfig.DEBUG &&
                    Prefs.of(this).getBoolean("debug_generic_only", false)
                LauncherGuard.blockReason(
                    root, home, height,
                    useKnownIds = !genericOnly,
                    debug = if (BuildConfig.DEBUG && Prefs.of(this).getBoolean("debug_dump", false)) {
                        { msg -> Log.d(TAG, msg) }
                    } else {
                        null
                    },
                )
            }
            // Walk the visible tree rather than findAccessibilityNodeInfosByViewId:
            // newer SystemUI builds Quick Settings with Compose, and the id
            // lookup doesn't reach those nodes (verified on Pixel, Android 17).
            Surface.LOCK_SCREEN ->
                findVisibleId(root, LOCK_SCREEN_BLOCKING_IDS) ?: legacyShadeOpen(root)
            Surface.APP -> null
        }
        if (reason != null) log { "blocked by $reason" }
        return reason
    }

    /**
     * Android 12–13 don't expose the Quick Settings tiles to accessibility, so
     * the tile check above can't see an open shade there. Their QS container
     * is empty while collapsed and has content when pulled down (verified on
     * emulators: 0 vs 2 children). Newer versions keep content in it even when
     * collapsed, so this check is limited to Android 13 and older.
     */
    private fun legacyShadeOpen(root: AccessibilityNodeInfo): String? {
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.TIRAMISU) return null
        val id = "$SYSTEM_UI:id/quick_settings_container"
        val open = root.findAccessibilityNodeInfosByViewId(id).any { it.isVisibleToUser && it.childCount > 0 }
        return if (open) id else null
    }

    /**
     * First visible node whose view name (the part after ":id/") is in
     * [names], searching only through visible nodes. Matching the short name
     * ignores the package prefix, which differs between system images and
     * phone makers' SystemUI builds.
     */
    private fun findVisibleId(root: AccessibilityNodeInfo, names: Set<String>): String? {
        fun walk(node: AccessibilityNodeInfo?, depth: Int): String? {
            if (node == null || depth > 40 || !node.isVisibleToUser) return null
            node.viewIdResourceName?.let { if (it.substringAfter(":id/") in names) return it }
            for (i in 0 until node.childCount) walk(node.getChild(i), depth + 1)?.let { return it }
            return null
        }
        return walk(root, 0)
    }

    /** Debug aid: names of visible views and scrollable lists in the active window (no text). */
    private fun visibleIds(): Set<String> {
        val out = sortedSetOf<String>()
        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 40 || !node.isVisibleToUser) return
            node.viewIdResourceName?.substringAfter(":id/")?.let { out += it }
            if (node.isScrollable) {
                val b = Rect().also { node.getBoundsInScreen(it) }
                val ci = node.collectionInfo
                out += "SCROLL[${node.className?.toString()?.substringAfterLast('.')} " +
                    "id=${node.viewIdResourceName?.substringAfter(":id/")} ${b.width()}x${b.height()} " +
                    "rows=${ci?.rowCount} cols=${ci?.columnCount}]"
            }
            for (i in 0 until node.childCount) walk(node.getChild(i), depth + 1)
        }
        walk(rootInActiveWindow, 0)
        return out
    }

    private var homeCandidatesCache: Set<String>? = null

    /** A launcher-capable app already found not to be the home app; skips re-checking it per event. */
    private var notHomeMemo: String? = null
    private var lastForeground: String? = null

    /**
     * Every installed app that can act as a home screen (cached; launchers
     * rarely change). Excludes the system chooser and Settings' fallback home,
     * which aren't real launchers.
     */
    private fun homeCandidates(): Set<String> = homeCandidatesCache ?: run {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        packageManager.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName }
            .filter { it !in NOT_LAUNCHERS }
            .toSet()
            .also { homeCandidatesCache = it }
    }

    /** The default home app, or null if none is set (Android then shows its chooser). */
    private fun resolveHomePackage(): String? {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
            ?.takeIf { it !in NOT_LAUNCHERS }
    }

    /**
     * Is [pkg] the home screen? The user may switch launchers at any time, or
     * have no default (always picking "Just once"), so a launcher-capable app
     * in front is checked once against the default; with no default set, the
     * launcher in front counts as home.
     */
    private fun isHomeApp(pkg: String): Boolean {
        if (pkg == homePackage) return true
        if (pkg == notHomeMemo || pkg !in homeCandidates()) return false
        val default = resolveHomePackage()
        if (default == null || default == pkg) {
            homePackage = pkg
            notHomeMemo = null
            log { "home app is now $pkg${if (default == null) " (no default launcher set)" else ""}" }
            return true
        }
        homePackage = default
        notHomeMemo = pkg
        return false
    }

    // ---- misc -------------------------------------------------------------------

    private var tornDown = false

    // Idempotent per service object. Clears the shared `instance` only if it
    // still points at this object: an old service's late onDestroy must not
    // wipe a newer, live one.
    private fun tearDown() {
        if (tornDown) return
        tornDown = true
        handler.removeCallbacksAndMessages(null)
        Prefs.of(this).unregisterOnSharedPreferenceChangeListener(this)
        runCatching { unregisterReceiver(screenReceiver) }
        runCatching { unregisterReceiver(packageReceiver) }
        watcher?.hide()
        strip?.hide()
        fade?.hide()
        torch?.release()
        watcher = null
        strip = null
        fade = null
        torch = null
        surface = null
        if (instance === this) instance = null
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
        private const val PASS_THROUGH_MS = 600L
        private const val SYSTEM_UI = "com.android.systemui"

        /** HOME handlers that aren't launchers: the system chooser and Settings' fallback home. */
        private val NOT_LAUNCHERS = setOf("android", "com.android.settings")

        /**
         * SystemUI views over the lock screen that must never trigger:
         * the notification shade / Quick Settings (pulling it down reports no
         * events until it is open, so the swipe looks like a tap) and
         * PIN / pattern / password entry.
         */
        private val LOCK_SCREEN_BLOCKING_IDS = setOf(
            // The Quick Settings *tiles*, not their container: the container
            // stays "visible" while collapsed (Android 12–13 empty, Pixel on
            // Android 17 with one child), so only the tiles mean "shade open".
            "quick_qs_panel",              // verified on Pixel, Android 17
            "qqs_tile_layout",             // verified on Pixel, Android 17
            "quick_settings_panel",        // verified on Android 15
            "qs_pager",                    // verified on Android 15
            "split_shade_status_bar",      // shade header; verified on Android 15 and Pixel 17
            "keyguard_security_container", // verified on Pixel, Android 17 (all bouncer types)
            "pinEntry",                    // verified on Pixel, Android 17
            "lockPatternView",             // AOSP pattern view
            "passwordEntry",               // AOSP password field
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
