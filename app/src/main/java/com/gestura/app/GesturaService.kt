package com.gestura.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Path
import android.graphics.Rect
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager
import android.provider.MediaStore
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.compose.ui.graphics.vector.ImageVector
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WavingHand
import com.gestura.app.island.IslandAlert
import com.gestura.app.island.IslandContent
import com.gestura.app.island.IslandController
import com.gestura.app.island.islandAllowed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Double-tap the home screen to lock (or another chosen action), double-tap
 * the lock screen to turn the display off, double-tap the status bar inside
 * apps, and optionally triple-tap for a second action. Also runs the extra
 * gestures: motion and proximity ([MotionHub]), volume-key holds
 * ([VolumeKeys]), edge handles ([EdgeHandles]), the floating button
 * ([FloatingButton]), the shortcuts panel ([ShortcutsPanel]) and status-bar
 * brightness ([BrightnessSlide]).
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
class GesturaService : AccessibilityService(), SharedPreferences.OnSharedPreferenceChangeListener,
    EdgeHandles.Listener, FloatingButton.Listener {

    private enum class Surface { HOME, LOCK_SCREEN, APP }

    /** What is in front right now; null while the screen is off. */
    private data class Front(
        val locked: Boolean,
        /** An app (camera, call, alarm) shown over the lock screen. */
        val appOverLock: Boolean,
        /** The app in front, or null if it isn't an app (shade, our own panel, …). */
        val pkg: String?,
        val isHome: Boolean,
        val statusBarHeight: Int,
        val keyboard: Boolean,
    )

    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val screenTaps = TapSequenceDetector()
    private val stripTaps = TapSequenceDetector()
    private val edgeTaps = TapSequenceDetector()

    private var watcher: TouchWatcher? = null
    private var strip: StatusBarStrip? = null
    private var fade: FadeOverlay? = null
    private var torch: Torch? = null
    private var hud: Hud? = null
    private var island: IslandController? = null
    private var adjustCard: EdgeAdjustCard? = null
    private var panel: ShortcutsPanel? = null
    private var edges: EdgeHandles? = null
    private var edgeBubble: EdgeBubble? = null
    /** What the edge handles look like right now (null while hidden), so the floating button can keep clear. */
    private var edgesShown: EdgeHandles.Config? = null
    private var bubble: FloatingButton? = null
    private var keepAwake: KeepAwake? = null
    private var runner: ActionRunner? = null
    private var motion: MotionHub? = null
    private var volume: VolumeKeys? = null
    private var brightness: BrightnessSlide? = null

    private var surface: Surface? = null
    private var homePackage: String? = null
    private var pending: Runnable? = null
    private var edgePending: Runnable? = null
    /** Where the finger is on the edge during a swipe (screen y), so the panel opens there. */
    private var edgeY: Float? = null
    private var stripSuppressedUntil = 0L
    private var edgesSuppressedUntil = 0L
    private val gameCache = HashMap<String, Boolean>()
    private var cameraApps: Set<String>? = null
    private var flipRestore: (() -> Unit)? = null

    private lateinit var keyguard: KeyguardManager
    private lateinit var power: PowerManager
    private lateinit var audio: AudioManager

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                keepAwake?.turnOff() // "keep screen on" lasts until the screen goes off
                fade?.hide()
                panel?.remove()
                hud?.hide()
                island?.screenOff()
                volume?.cancel()
                EdgeAdjust.active.value = false
            }
            if (intent.action == Intent.ACTION_SCREEN_ON) island?.screenOn()
            if (intent.action == Intent.ACTION_USER_PRESENT) island?.unlocked()
            if (intent.action != Intent.ACTION_USER_PRESENT) motion?.update(power.isInteractive)
            refresh()
        }
    }

    /** A launcher or game was installed/removed: forget what we cached about apps. */
    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            homeCandidatesCache = null
            cameraApps = null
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
        audio = getSystemService(AudioManager::class.java)
        homePackage = resolveHomePackage()
        watcher = TouchWatcher(this) { onScreenTouchDown() }
        fade = FadeOverlay(this)
        torch = runCatching { Torch(this) }.getOrNull()
        island = IslandController(this)
        hud = Hud(this) { island?.hudSink() }
        adjustCard = EdgeAdjustCard(this) { finishEdgeAdjust() }
        brightness = BrightnessSlide(this) { hud }
        strip = StatusBarStrip(this, ::onStripTap, ::onStripSwipeDown, object : StatusBarStrip.Slide {
            override fun enabled() = GesturePrefs.on(this@GesturaService, GesturePrefs.BRIGHTNESS_ON)
            override fun begin() = brightness?.begin() ?: false
            override fun update(fractionOfWidth: Float) {
                brightness?.update(fractionOfWidth)
            }
            override fun end() {
                brightness?.end()
            }
        }) { island?.raise() }
        keepAwake = KeepAwake(this)
        val actions = ActionRunner(this, { torch }, { hud }, { keepAwake })
        runner = actions
        panel = ShortcutsPanel(this, actions::state, ::onPanelPick, ::onPanelToggle) { refresh() }
        edges = EdgeHandles(this, this)
        edgeBubble = EdgeBubble(this)
        bubble = FloatingButton(this, this)
        motion = MotionHub(this, ::onMotion)
        volume = VolumeKeys(
            this,
            ::volumeKeysApply,
            onHold = { slot -> runGesture(GesturePrefs.action(this, slot)) },
            islandReady = { island?.volumeReady() == true },
            showInIsland = { island?.showVolume() },
        )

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

        // Moving and resizing the edge handles on screen.
        scope.launch {
            EdgeAdjust.active.collect { on ->
                if (on) adjustCard?.show() else adjustCard?.hide()
                refresh()
            }
        }

        // A gesture page in the app is open: run its detector for the live tester.
        scope.launch {
            GestureLab.testing.collect {
                motion?.update(power.isInteractive)
                refresh()
            }
        }

        Watchdog.schedule(this)
        Watchdog.check(this) // clears any "Gestura is off" notification

        log { "service connected, home=$homePackage" }
        updateKeyFilter()
        motion?.update(power.isInteractive)
        refresh()
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) {
        when {
            key == Prefs.KEY_HOME || key == Prefs.KEY_LOCK_SCREEN || key == Prefs.KEY_STATUS_BAR ||
                key == Prefs.KEY_IGNORE_GAMES || key == Prefs.KEY_EXCLUDED_APPS -> refresh()
            GesturePrefs.isGestureKey(key) -> {
                if (key!!.startsWith("island_")) island?.refreshSettings(key)
                updateKeyFilter()
                motion?.update(power.isInteractive)
                refresh()
            }
            // Debug builds: on-device tests act as if a motion gesture was just detected,
            // to check everything after detection (actions, pocket protection, lock screen).
            BuildConfig.DEBUG && key == DEBUG_FIRE -> {
                val name = prefs?.getString(key, null) ?: return
                prefs.edit().remove(key).apply()
                MotionHub.Gesture.entries.firstOrNull { it.name == name }?.let {
                    log { "debug fire $it" }
                    onMotion(it)
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        when (event?.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED,
            AccessibilityEvent.TYPE_VIEW_LONG_CLICKED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> markUiActivity(event)

            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                event.packageName?.let { RecentApps.onForeground(this, it.toString()) }
                markUiActivity(event)
                refresh()
            }

            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> refresh()

            else -> Unit
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean = volume?.onKeyEvent(event) ?: false

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        edges?.relayout()
        bubble?.relayout()
        island?.refreshSettings()
        refresh()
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
        if (overlay != null && power.isInteractive && Prefs.fade(this) &&
            runCatching { overlay.play(doLock) }.getOrDefault(false)
        ) {
            return true
        }
        val ok = performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        onLocked(ok)
        return ok
    }

    // ---- home & lock screen taps ---------------------------------------------

    private fun onScreenTouchDown() {
        motion?.onTouch()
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
            val blocked = blockReason(expected) ?: "phone swung (chop or shake)".takeIf {
                motion?.swungWithin(delay + SWING_GUARD_MS) == true
            }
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
        motion?.onUiActivity()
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
        when (surface) {
            Surface.APP -> Unit
            // On the home screen the watcher already counted this touch.
            Surface.HOME, Surface.LOCK_SCREEN -> return
            // The strip is only there for brightness sliding: let the tap through.
            null -> return passThroughTap(x, y, Layer.STRIP)
        }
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
            if (taps == 1) passThroughTap(x, y, Layer.STRIP) else runFor(Surface.APP, taps)
        }
    }

    private fun onStripSwipeDown(twoFingers: Boolean) {
        cancelPending()
        stripTaps.reset()
        performGlobalAction(
            if (twoFingers) GLOBAL_ACTION_QUICK_SETTINGS else GLOBAL_ACTION_NOTIFICATIONS
        )
    }

    private enum class Layer { STRIP, EDGES }

    /** Lets a tap on one of Gestura's strips reach the app underneath. */
    private fun passThroughTap(x: Float, y: Float, layer: Layer) {
        val until = SystemClock.uptimeMillis() + PASS_THROUGH_MS
        when (layer) {
            Layer.STRIP -> {
                stripSuppressedUntil = until
                strip?.hide()
            }
            Layer.EDGES -> {
                edgesSuppressedUntil = until
                edges?.hide()
                edgeBubble?.hide()
            }
        }
        val before = front()?.pkg
        handler.postDelayed(Runnable {
            // The app may have changed in the meantime; never tap into another screen.
            if (front()?.pkg == null || front()?.pkg != before) {
                restoreLayers()
                return@Runnable
            }
            val path = Path().apply { moveTo(x, y) }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 40))
                .build()
            val restore = object : GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) = restoreLayers()
                override fun onCancelled(g: GestureDescription?) = restoreLayers()
            }
            if (!dispatchGesture(gesture, restore, handler)) restoreLayers()
        }, 40)
    }

    private fun restoreLayers() {
        handler.postDelayed({
            stripSuppressedUntil = 0L
            edgesSuppressedUntil = 0L
            refresh()
        }, 60)
    }

    // ---- edge handles ------------------------------------------------------------------

    override fun onEdgeMove(side: Side, move: EdgeMove) {
        cancelEdgePending()
        val choice = GesturePrefs.action(this, GesturePrefs.edge(side, move))
        log { "edge $side $move -> ${choice.encode()}" }
        edgeIcon(side, move)?.let { edgeBubble?.fire(it) }
        // A swipe in that has no action of its own is still Android's back gesture.
        if (choice.isNone && move in BACK_MOVES) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            return
        }
        runGesture(choice, PanelAnchor(side, edgeY))
    }

    override fun onEdgeDown(side: Side) {
        edgeY = null
        edgeBubble?.prepare(side)
    }

    override fun onEdgeDrag(side: Side, y: Float, pull: Float, move: EdgeMove?) {
        edgeY = y
        edgeBubble?.drag(y, pull, move?.let { edgeIcon(side, it) })
    }

    override fun onEdgeRelease(side: Side) {
        edgeBubble?.release()
    }

    /** The icon of what [move] on [side] runs, or null if it runs nothing. */
    private fun edgeIcon(side: Side, move: EdgeMove): ImageVector? {
        val choice = GesturePrefs.action(this, GesturePrefs.edge(side, move))
        return when {
            !choice.isNone -> choice.action.icon
            move in BACK_MOVES -> TapAction.BACK.icon
            else -> null
        }
    }

    override fun onEdgeTap(side: Side, x: Float, y: Float) {
        val double = GesturePrefs.action(this, GesturePrefs.edge(side, EdgeMove.DOUBLE_TAP))
        if (double.isNone) return passThroughTap(x, y, Layer.EDGES)
        val taps = edgeTaps.onDown(SystemClock.uptimeMillis(), Prefs.timeout(this), 2)
        cancelEdgePending()
        if (taps >= 2) {
            edgeTaps.reset()
            runGesture(double, PanelAnchor(side))
            return
        }
        val r = Runnable {
            edgePending = null
            edgeTaps.reset()
            passThroughTap(x, y, Layer.EDGES)
        }
        edgePending = r
        handler.postDelayed(r, Prefs.timeout(this))
    }

    override fun onEdgeThreshold() = buzz(VibrationEffect.EFFECT_TICK)

    override fun onEdgeAdjusted(side: Side, positionPermille: Int, lengthDp: Int) {
        Prefs.of(this).edit()
            .putInt(GesturePrefs.edgePosition(side), positionPermille)
            .putInt(GesturePrefs.edgeLength(side), lengthDp)
            .apply()
    }

    private fun cancelEdgePending() {
        edgePending?.let { handler.removeCallbacks(it) }
        edgePending = null
    }

    // ---- floating button ---------------------------------------------------------------

    private fun bubbleSlot(press: FloatingButton.Press) = when (press) {
        FloatingButton.Press.TAP -> GesturePrefs.BUBBLE_TAP
        FloatingButton.Press.DOUBLE -> GesturePrefs.BUBBLE_DOUBLE
        FloatingButton.Press.LONG -> GesturePrefs.BUBBLE_LONG
    }

    override fun hasAction(press: FloatingButton.Press): Boolean =
        !GesturePrefs.action(this, bubbleSlot(press)).isNone

    override fun onBubble(press: FloatingButton.Press, side: Side) {
        runGesture(GesturePrefs.action(this, bubbleSlot(press)), PanelAnchor(side, bubble?.centerY))
    }

    override fun onBubbleMoved(side: Side, yFraction: Float) {
        Prefs.of(this).edit()
            .putString(GesturePrefs.BUBBLE_SIDE, side.name)
            .putInt(GesturePrefs.BUBBLE_Y, (yFraction * 1000).toInt())
            .apply()
    }

    // ---- shortcuts panel ---------------------------------------------------------------

    /**
     * Opens the shortcuts panel on [side] (centred if null), level with [y]
     * (screen pixels; the middle of the screen if null).
     */
    fun openPanel(side: Side?, y: Float? = null): Boolean {
        val p = panel ?: return false
        if (p.isOpen) {
            p.close()
            return true
        }
        val ok = p.open(side, y, RecentApps.forPanel(this, GesturePrefs.int(this, GesturePrefs.PANEL_COLUMNS)))
        refresh() // hides the handles and floating button while it's open
        return ok
    }

    private fun onPanelPick(item: PanelItem) {
        val choice = when (item) {
            is PanelItem.Action -> ActionChoice(item.action)
            is PanelItem.App -> ActionChoice(TapAction.OPEN_APP, item.packageName)
        }
        runner?.run(choice)
    }

    /** A toggle in the open panel: flip it and keep the panel open. */
    private fun onPanelToggle(action: TapAction) {
        runner?.run(ActionChoice(action))
    }

    private fun finishEdgeAdjust() {
        EdgeAdjust.active.value = false
        buzz(VibrationEffect.EFFECT_CLICK)
        openSettings(Feature.EDGE)
    }

    /** Opens Gestura's settings on [feature]'s page (the panel's Edit button). */
    /** The island page's "Send a test alert". */
    fun islandTest() {
        island?.post(IslandAlert("test", IslandContent(Icons.Rounded.WavingHand, getString(R.string.island_test_alert)), 3000))
    }

    fun openSettings(feature: Feature) {
        runCatching { startActivity(MainActivity.intentFor(this, feature)) }
    }

    // ---- motion, sensors and buttons -----------------------------------------------------

    private fun onMotion(g: MotionHub.Gesture) {
        when (g) {
            MotionHub.Gesture.FLIP_DOWN -> return flipDown()
            MotionHub.Gesture.FLIP_UP -> return flipUp()
            else -> Unit
        }
        if (inCall()) return
        val screenOn = power.isInteractive
        if (g == MotionHub.Gesture.PUT_AWAY) {
            if (screenOn) lock()
            return
        }
        val isMovement = g.feature in MOVEMENTS
        if (isMovement && screenOn && keyguard.isKeyguardLocked &&
            !GesturePrefs.on(this, GesturePrefs.MOTION_LOCK_SCREEN)
        ) return
        val slot = when (g) {
            MotionHub.Gesture.CHOP -> GesturePrefs.CHOP
            MotionHub.Gesture.TWIST -> GesturePrefs.TWIST
            MotionHub.Gesture.BACK_TAP_2 -> GesturePrefs.BACK_TAP_DOUBLE
            MotionHub.Gesture.BACK_TAP_3 -> GesturePrefs.BACK_TAP_TRIPLE
            MotionHub.Gesture.SHAKE -> GesturePrefs.SHAKE
            MotionHub.Gesture.WAVE -> GesturePrefs.WAVE
            MotionHub.Gesture.WAVE_TWICE -> GesturePrefs.WAVE_TWICE
            MotionHub.Gesture.COVER_HOLD -> GesturePrefs.COVER_HOLD
            else -> return
        }
        val choice = GesturePrefs.action(this, slot)
        if (choice.isNone) return
        // In a pocket or bag, movements are walking, not gestures.
        if (isMovement && GesturePrefs.on(this, GesturePrefs.POCKET_GUARD)) {
            motion?.checkCovered { covered ->
                if (covered) log { "$g ignored: in a pocket" } else runGesture(choice)
            }
        } else {
            runGesture(choice)
        }
    }

    private fun runGesture(choice: ActionChoice, anchor: PanelAnchor? = null) {
        runner?.run(choice, anchor) { ok -> if (ok) Prefs.recordSuccess(this) }
    }

    private fun inCall(): Boolean = audio.mode != AudioManager.MODE_NORMAL

    /** Face down: turn on the chosen quiet mode, remembering how to undo it. */
    private fun flipDown() {
        if (flipRestore != null) return
        val nm = getSystemService(NotificationManager::class.java)
        when (GesturePrefs.flipMode(this)) {
            FlipMode.DND, FlipMode.PRIORITY_ALARMS -> {
                if (!nm.isNotificationPolicyAccessGranted) return
                if (nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) return
                val filter = if (GesturePrefs.flipMode(this) == FlipMode.DND) {
                    NotificationManager.INTERRUPTION_FILTER_PRIORITY
                } else {
                    NotificationManager.INTERRUPTION_FILTER_ALARMS
                }
                nm.setInterruptionFilter(filter)
                flipRestore = {
                    if (nm.currentInterruptionFilter == filter) {
                        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                    }
                }
            }
            FlipMode.VIBRATE -> {
                if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
                if (runCatching { audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE }.isFailure) return
                flipRestore = {
                    if (audio.ringerMode == AudioManager.RINGER_MODE_VIBRATE) {
                        runCatching { audio.ringerMode = AudioManager.RINGER_MODE_NORMAL }
                    }
                }
            }
        }
        log { "flip: quiet on" }
        buzz(VibrationEffect.EFFECT_DOUBLE_CLICK, always = true)
    }

    private fun flipUp() {
        val restore = flipRestore ?: return
        flipRestore = null
        restore()
        log { "flip: quiet off" }
        buzz(VibrationEffect.EFFECT_CLICK, always = true)
    }

    private fun volumeKeysApply(): Boolean {
        if (!power.isInteractive) return false
        if (keyguard.isKeyguardLocked && !GesturePrefs.on(this, GesturePrefs.VOLUME_LOCK_SCREEN)) return false
        return lastForeground !in cameraPackages()
    }

    /** Camera apps use the volume keys as a shutter button. */
    private fun cameraPackages(): Set<String> = cameraApps ?: run {
        listOf(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA, MediaStore.INTENT_ACTION_VIDEO_CAMERA)
            .flatMap { packageManager.queryIntentActivities(Intent(it), 0) }
            .map { it.activityInfo.packageName }
            .toSet()
            .also { cameraApps = it }
    }

    /** Ask Android for key events only while a volume-key hold is set up. */
    private fun updateKeyFilter() {
        val info = serviceInfo ?: return
        val want = volume?.wanted() == true
        val has = info.flags and AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS != 0
        if (want == has) return
        info.flags = if (want) {
            info.flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        } else {
            info.flags and AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS.inv()
        }
        serviceInfo = info
        if (!want) volume?.cancel()
    }

    // ---- running actions -------------------------------------------------------

    private fun runFor(surface: Surface, taps: Int) {
        val choice = when {
            taps >= 3 -> Prefs.tripleAction(this)
            surface == Surface.LOCK_SCREEN -> ActionChoice.of(TapAction.LOCK) // display off
            else -> Prefs.doubleAction(this)
        }
        // Count a success only once the action really happened (a faded lock
        // reports its result after the fade).
        runner?.run(choice) { ok ->
            log { "run ${choice.encode()} on $surface -> $ok" }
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
    }

    private fun maxTaps() = if (Prefs.tripleAction(this).isNone) 2 else 3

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
        val f = front()
        val now = surfaceOf(f)
        if (now != surface) {
            log { "surface $surface -> $now" }
            // A pending action or status-bar pass-through belongs to the old
            // surface; never let it fire on the new one.
            cancelPending()
            screenTaps.reset()
            stripTaps.reset()
            surface = now
        }
        // Screen touches are needed for home/lock-screen taps, and to tell
        // back taps from taps on the screen.
        val backTap = GesturePrefs.on(this, GesturePrefs.BACK_TAP_ON) || GestureLab.testing.value == Feature.BACK_TAP
        if (now == Surface.HOME || now == Surface.LOCK_SCREEN || (f != null && backTap)) {
            watcher?.show()
        } else {
            watcher?.hide()
        }

        val inApp = f != null && !f.locked && f.pkg != null && f.statusBarHeight > 0
        val brightnessStrip = inApp && GesturePrefs.on(this, GesturePrefs.BRIGHTNESS_ON) &&
            (f!!.isHome || !isExcluded(f.pkg!!))
        if ((now == Surface.APP || brightnessStrip) && f != null) {
            if (SystemClock.uptimeMillis() >= stripSuppressedUntil) strip?.show(f.statusBarHeight)
        } else {
            strip?.hide()
        }
        updateEdges(f)
        updateBubble(f)
        updateIsland(f)
    }

    private fun hiddenFor(f: Front, hideFullscreen: String, hideKeyboard: String): Boolean =
        (GesturePrefs.on(this, hideFullscreen) && !f.isHome && !f.locked && f.statusBarHeight == 0) ||
            (GesturePrefs.on(this, hideKeyboard) && f.keyboard)

    private fun updateEdges(f: Front?) {
        val e = edges ?: return
        val adjusting = EdgeAdjust.active.value && f != null && !f.locked
        val show = adjusting || f != null && GesturePrefs.on(this, GesturePrefs.EDGE_ON) && panel?.isOpen != true &&
            !f.locked && f.pkg != null && (f.isHome || !isExcluded(f.pkg)) &&
            !hiddenFor(f, GesturePrefs.EDGE_HIDE_FULLSCREEN, GesturePrefs.EDGE_HIDE_KEYBOARD) &&
            SystemClock.uptimeMillis() >= edgesSuppressedUntil
        if (!show) {
            e.hide()
            edgesShown = null
            return
        }
        fun span(side: Side, onKey: String) = if (GesturePrefs.on(this, onKey)) {
            EdgeHandles.Span(
                GesturePrefs.int(this, GesturePrefs.edgePosition(side)),
                GesturePrefs.int(this, GesturePrefs.edgeLength(side)).coerceAtMost(GesturePrefs.MAX_EXCLUSION_DP),
            )
        } else {
            null
        }
        val left = span(Side.LEFT, GesturePrefs.EDGE_LEFT)
        val right = span(Side.RIGHT, GesturePrefs.EDGE_RIGHT)
        // Only wait for a hold where one does something; elsewhere a slow swipe stays a swipe.
        val holdSides = Side.entries.filter {
            !GesturePrefs.action(this, GesturePrefs.edge(it, EdgeMove.SWIPE_IN_HOLD)).isNone
        }.toSet()
        val config = EdgeHandles.Config(
            left = left,
            right = right,
            widthDp = GesturePrefs.int(this, GesturePrefs.EDGE_WIDTH_DP),
            style = GesturePrefs.edgeStyle(this),
            holdSides = holdSides,
            editing = adjusting,
        )
        e.show(config)
        edgesShown = config
    }

    private fun updateIsland(f: Front?) {
        val i = island ?: return
        // An app shown over the lock screen (camera, call) counts as an app: fullscreen hides it.
        val locked = f != null && f.locked && !f.appOverLock
        i.setFront(f?.pkg, f?.locked == true)
        i.setVisibleContext(
            f != null && islandAllowed(
                on = GesturePrefs.on(this, GesturePrefs.ISLAND_ON),
                geoVisible = i.geoVisible,
                locked = locked,
                lockPref = GesturePrefs.on(this, GesturePrefs.ISLAND_LOCK_SCREEN),
                pkg = f.pkg,
                isHome = f.isHome,
                statusBarHeight = f.statusBarHeight,
                excluded = f.pkg != null && !f.isHome && isExcluded(f.pkg),
            ),
        )
    }

    private fun updateBubble(f: Front?) {
        val b = bubble ?: return
        val allowedHere = when {
            f == null -> false
            f.locked -> GesturePrefs.on(this, GesturePrefs.BUBBLE_LOCK_SCREEN) && !f.appOverLock
            else -> f.pkg != null && (f.isHome || !isExcluded(f.pkg))
        }
        val show = allowedHere && GesturePrefs.on(this, GesturePrefs.BUBBLE_ON) && panel?.isOpen != true &&
            !EdgeAdjust.active.value &&
            !hiddenFor(f!!, GesturePrefs.BUBBLE_HIDE_FULLSCREEN, GesturePrefs.BUBBLE_HIDE_KEYBOARD)
        if (!show) {
            b.hide()
            return
        }
        val prefs = Prefs.of(this)
        b.show(
            FloatingButton.Config(
                sizeDp = GesturePrefs.int(this, GesturePrefs.BUBBLE_SIZE_DP),
                idleAlpha = GesturePrefs.int(this, GesturePrefs.BUBBLE_IDLE_ALPHA) / 100f,
                side = if (prefs.getString(GesturePrefs.BUBBLE_SIDE, null) == Side.LEFT.name) Side.LEFT else Side.RIGHT,
                yFraction = prefs.getInt(GesturePrefs.BUBBLE_Y, DEFAULT_BUBBLE_Y) / 1000f,
                leftInsetDp = edgesShown?.takeIf { it.left != null }?.widthDp ?: 0,
                rightInsetDp = edgesShown?.takeIf { it.right != null }?.widthDp ?: 0,
            ),
        )
    }

    private fun front(): Front? {
        if (!power.isInteractive) return null
        val all = windows
        val focused = all.firstOrNull { it.isActive }
        // Gestura's own reply box takes focus while typing (with a moment of no focus on the way);
        // the app under it is still in front.
        val replying = island?.replyOpen == true
        val active = if (replying && (focused == null || focused.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY)) {
            all.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION } ?: focused
        } else {
            focused
        }
        val keyboard = all.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }

        if (keyguard.isKeyguardLocked) {
            return Front(
                locked = true,
                appOverLock = active?.type == AccessibilityWindowInfo.TYPE_APPLICATION,
                pkg = null, isHome = false, statusBarHeight = 0, keyboard = keyboard,
            )
        }
        val pkg = active?.takeIf { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            ?.root?.packageName?.toString()
            ?: return Front(false, false, null, false, 0, keyboard)
        if (pkg != lastForeground) {
            lastForeground = pkg
            notHomeMemo = null // a new app in front: re-check it once
        }
        return Front(
            locked = false,
            appOverLock = false,
            pkg = pkg,
            isHome = isHomeApp(pkg),
            statusBarHeight = visibleStatusBarHeight(all),
            keyboard = keyboard,
        )
    }

    private fun surfaceOf(f: Front?): Surface? = when {
        f == null -> null
        // An app shown over the lock screen (camera, incoming call, alarm) wins.
        f.locked -> if (!Prefs.lockScreen(this) || f.appOverLock) null else Surface.LOCK_SCREEN
        f.pkg == null -> null
        f.isHome -> if (Prefs.homeEnabled(this)) Surface.HOME else null
        !Prefs.statusBar(this) || isExcluded(f.pkg) -> null
        f.statusBarHeight > 0 -> Surface.APP
        else -> null
    }

    private fun currentSurface(): Surface? = surfaceOf(front())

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
        scope.cancel()
        Prefs.of(this).unregisterOnSharedPreferenceChangeListener(this)
        runCatching { unregisterReceiver(screenReceiver) }
        runCatching { unregisterReceiver(packageReceiver) }
        watcher?.hide()
        strip?.hide()
        fade?.hide()
        hud?.hide()
        island?.destroy()
        adjustCard?.hide()
        keepAwake?.turnOff()
        panel?.remove()
        edges?.hide()
        edgeBubble?.hide()
        bubble?.hide()
        motion?.release()
        volume?.cancel()
        flipRestore?.invoke()
        torch?.release()
        watcher = null
        strip = null
        fade = null
        hud = null
        island = null
        panel = null
        edges = null
        bubble = null
        motion = null
        volume = null
        runner = null
        brightness = null
        torch = null
        flipRestore = null
        surface = null
        if (instance === this) instance = null
    }

    /** A short haptic tick, if the user wants them. [always] ignores that setting (flip confirmation). */
    fun buzz(effect: Int = VibrationEffect.EFFECT_CLICK, always: Boolean = false) {
        if (!always && !Prefs.haptics(this)) return
        val vibrator = getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return
        vibrator.vibrate(VibrationEffect.createPredefined(effect))
    }

    private inline fun log(message: () -> String) {
        if (BuildConfig.DEBUG) Log.d(TAG, message())
    }

    companion object {
        private val BACK_MOVES = setOf(EdgeMove.SWIPE_IN, EdgeMove.SWIPE_IN_UP, EdgeMove.SWIPE_IN_DOWN)

        private const val TAG = "Gestura"
        private const val DEBUG_FIRE = "debug_fire"
        private const val CONFIRM_DELAY_MS = 150L
        /** How long before a double tap is confirmed a swing of the phone still voids it. */
        private const val SWING_GUARD_MS = 1000L
        private const val PASS_THROUGH_MS = 600L
        private const val SYSTEM_UI = "com.android.systemui"
        private const val DEFAULT_BUBBLE_Y = 400

        /** Gestures made by moving the phone (a pocket can fake these). */
        private val MOVEMENTS = setOf(Feature.CHOP, Feature.TWIST, Feature.SHAKE, Feature.BACK_TAP)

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
        var instance: GesturaService? = null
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
