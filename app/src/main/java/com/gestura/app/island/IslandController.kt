package com.gestura.app.island

import android.content.Intent
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import com.gestura.app.BuildConfig
import com.gestura.app.GesturaService
import com.gestura.app.GesturePrefs
import com.gestura.app.R
import com.gestura.app.volumeFraction
import com.gestura.app.volumeIndex
import kotlin.math.roundToInt

/** Offers a HUD message to the island; true means the island took it and the HUD stays quiet. */
fun routeHud(sink: ((IslandAlert) -> Boolean)?, alert: IslandAlert): Boolean = sink?.invoke(alert) ?: false

/**
 * Where the island may show. Like the status bar it belongs to: not in fullscreen apps, not
 * with the shade or Gestura's panel in front, on the lock screen only if the user allows it,
 * never in excluded apps (except the home screen).
 */
fun islandAllowed(
    on: Boolean,
    geoVisible: Boolean,
    locked: Boolean,
    lockPref: Boolean,
    pkg: String?,
    isHome: Boolean,
    statusBarHeight: Int,
    excluded: Boolean,
): Boolean = when {
    !on || !geoVisible -> false
    locked -> lockPref
    pkg == null -> false
    isHome -> true
    statusBarHeight == 0 -> false
    else -> !excluded
}

/**
 * Owns the island: the state, the overlay and the one timer. Everything runs on the main
 * thread. Nothing ticks unless an alert or an expanded card is waiting to time out.
 */
class IslandController(private val service: GesturaService) {

    private val handler = Handler(Looper.getMainLooper())
    private val state = IslandState(collapseMs())
    private val overlay = IslandOverlay(service, ::gesture, ::outside)
    private val tick = Runnable {
        state.tick(SystemClock.uptimeMillis())
        changed()
    }

    private var allowed = false
    private var screenOn = service.getSystemService(PowerManager::class.java).isInteractive
    private var geo = geometry()
    private val events = IslandEvents(service, this)
    private val sources = IslandSources(service, this)
    private val reply = ReplyWindow(service) { replyClosed() }
    private val widget = IslandWidget(service)
    /** The open card the reply box belongs to. */
    private var replyKey: String? = null

    /**
     * Folding, unfolding or a resolution change can move the camera without a configuration
     * change reaching the service. Pixels also report every refresh-rate switch here, so only a
     * real change in where the island sits re-renders.
     */
    private val displays = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId != Display.DEFAULT_DISPLAY) return
            val next = runCatching { geometry() }.getOrNull() ?: return
            if (next == geo) return
            geo = next
            render()
        }
    }

    /** The app in front and whether the phone is locked, for peek rules. */
    var frontPkg: String? = null
        private set
    var locked = false
        private set

    init {
        current = this
        state.keepCharging = GesturePrefs.on(service, GesturePrefs.ISLAND_KEEP_CHARGING)
        syncEvents()
        sources.sync(on())
        syncWidget()
        runCatching { service.getSystemService(DisplayManager::class.java).registerDisplayListener(displays, handler) }
    }

    fun setFront(pkg: String?, locked: Boolean) {
        frontPkg = pkg
        this.locked = locked
    }

    /** Notification access was granted, revoked or reconnected. */
    fun listenerChanged() = sources.sync(on())

    fun notificationPosted(n: IslandNotification, initial: Boolean) = sources.posted(n, initial)

    fun notificationRemoved(key: String) = sources.removed(key)

    /** False in landscape, so the service can leave the island out entirely. */
    val geoVisible: Boolean get() = geo.visible

    fun setVisibleContext(show: Boolean) {
        if (allowed == show) return
        allowed = show
        render()
    }

    fun screenOn() {
        screenOn = true
        syncEvents()
        render()
    }

    /** Forwarded from the service's ACTION_USER_PRESENT. */
    fun unlocked() = events.unlocked()

    fun screenOff() {
        screenOn = false
        state.screenOff()
        handler.removeCallbacks(tick)
        syncEvents()
        overlay.hide()
    }

    fun post(alert: IslandAlert) {
        // Alerts belong to the moment: nothing queues up while the screen is off.
        if (!on() || !screenOn) return
        state.post(alert, SystemClock.uptimeMillis())
        changed()
    }

    /** Posts only if nothing with the same key is showing or waiting (keeps Gestura's own, richer message). */
    fun postUnlessShowing(alert: IslandAlert) {
        if (!state.has(alert.key)) post(alert)
    }

    /** Updates an alert in place, only while it is still showing or waiting. */
    fun replaceIfShowing(alert: IslandAlert) {
        if (state.has(alert.key)) post(alert)
    }

    fun upsert(a: IslandActivity) {
        state.upsert(a)
        changed()
    }

    fun remove(key: String) {
        state.remove(key)
        changed()
    }

    /** An alert whose source went away (its notification was removed). */
    fun removeAlert(key: String) {
        state.removeAlert(key, SystemClock.uptimeMillis())
        changed()
    }

    /** A peek's button ran: the peek is done. */
    fun finishAlert(key: String) = removeAlert(key)

    fun acceptsHud(): Boolean = on() && GesturePrefs.on(service, GesturePrefs.ISLAND_ACTIONS) && overlay.isShown

    /** The HUD's routing hook: a sink while the island takes Gestura's own messages. */
    fun hudSink(): ((IslandAlert) -> Boolean)? = if (acceptsHud()) { a -> post(a); true } else null

    /** True while the reply box is open (it holds focus, so the service looks past it). */
    val replyOpen: Boolean get() = reply.isShown

    /** Opens a text box under the open notification card [alertKey]. */
    fun openReply(alertKey: String, hint: String, send: (String) -> Boolean) {
        val v = state.view
        if (BuildConfig.DEBUG) Log.d("Gestura", "island reply for $alertKey (showing ${v.alert?.key}, expanded ${v.expanded})")
        val alert = v.alert?.takeIf { it.key == alertKey && v.expanded } ?: return
        val d = service.resources.displayMetrics.density
        val top = geo.centerY + geo.compactHeight / 2 + (cardBodyDp(alert.content) * d).roundToInt() + (8 * d).roundToInt()
        replyKey = alertKey
        state.holdOpen = true
        changed()
        reply.show(top, hint) { text ->
            val sent = send(text)
            if (sent) {
                replyKey = null
                finishAlert(alertKey)
            }
            sent
        }
    }

    private fun replyClosed() {
        replyKey = null
        state.holdOpen = false
        state.touch(SystemClock.uptimeMillis())
        changed()
    }

    /** Can the island show the volume level right now (instead of Android's panel)? */
    fun volumeReady(): Boolean =
        GesturePrefs.on(service, GesturePrefs.ISLAND_VOLUME) && on() && screenOn && allowed && geo.visible && overlay.isShown &&
            // An open card would hold the level back until it closes: Android's panel shows it then.
            !state.view.expanded

    /** Shows media volume as a level the user can drag. */
    fun showVolume() {
        val audio = service.getSystemService(AudioManager::class.java)
        val stream = AudioManager.STREAM_MUSIC
        val min = runCatching { audio.getStreamMinVolume(stream) }.getOrDefault(0)
        val max = runCatching { audio.getStreamMaxVolume(stream) }.getOrDefault(15)
        val index = runCatching { audio.getStreamVolume(stream) }.getOrDefault(min)
        val fraction = volumeFraction(index, min, max)
        val icon = when {
            index <= min -> Icons.AutoMirrored.Rounded.VolumeOff
            fraction < 0.5f -> Icons.AutoMirrored.Rounded.VolumeDown
            else -> Icons.AutoMirrored.Rounded.VolumeUp
        }
        val set: (Float) -> Unit = { f ->
            val next = volumeIndex(f, min, max)
            if (next != runCatching { audio.getStreamVolume(stream) }.getOrNull()) {
                runCatching { audio.setStreamVolume(stream, next, 0) }
            }
            showVolume()
        }
        post(
            IslandAlert(
                "volume",
                IslandContent(
                    icon,
                    service.getString(R.string.island_volume_level, (fraction * 100).roundToInt()),
                    live = LiveDetail.Volume(fraction, set),
                ),
                VOLUME_MS,
            ),
        )
    }

    /** After a settings change ([key]) or a configuration change (null): size, fit, timeout, rotation. */
    fun refreshSettings(key: String? = null) {
        state.expandTimeoutMs = collapseMs()
        state.keepCharging = GesturePrefs.on(service, GesturePrefs.ISLAND_KEEP_CHARGING)
        geo = geometry()
        if (!on()) {
            // Turning the island off forgets everything, so it starts clean next time.
            state.screenOff()
            handler.removeCallbacks(tick)
        }
        // Restart so a changed event switch takes effect (the sticky battery reading re-syncs charging).
        if (restartsEvents(key)) {
            events.stop()
            syncEvents()
        }
        sources.sync(on())
        syncWidget()
        render()
    }

    /** Loads (or drops) the widget the user put in the island. */
    private fun syncWidget() {
        state.widget = widget.sync(on())
        overlay.setWidget(widget.view)
    }

    private fun syncEvents() {
        if (screenOn && on()) events.start() else events.stop()
    }

    /** Puts the island's touch area back above the status bar strip. */
    fun raise() = overlay.raise()

    fun destroy() {
        handler.removeCallbacksAndMessages(null)
        reply.hide()
        widget.stop()
        runCatching { service.getSystemService(DisplayManager::class.java).unregisterDisplayListener(displays) }
        events.stop()
        sources.stop()
        overlay.hide()
        if (current === this) current = null
    }

    /** Debug builds: lets on-device tests act as if the island was touched. */
    fun debugGesture(g: IslandGesture) = gesture(g)

    private fun on() = GesturePrefs.on(service, GesturePrefs.ISLAND_ON)

    private fun collapseMs() = GesturePrefs.int(service, GesturePrefs.ISLAND_COLLAPSE_S).coerceIn(2, 60) * 1000L

    private fun changed() {
        handler.removeCallbacks(tick)
        state.nextDeadline()?.let { handler.postAtTime(tick, it) }
        render()
    }

    private fun render() {
        // The box goes with its card: closed, replaced or hidden.
        val key = replyKey
        if (key != null && (state.view.alert?.key != key || !state.view.expanded || !screenOn || !allowed)) reply.hide()
        if (allowed && screenOn && geo.visible) {
            overlay.show(state.view, geo, GesturePrefs.on(service, GesturePrefs.ISLAND_HAPTICS))
        } else {
            overlay.hide()
        }
    }

    private fun gesture(g: IslandGesture) {
        val now = SystemClock.uptimeMillis()
        val v = state.view
        if (v.expanded) state.touch(now)
        val move = islandMove(g, v)
        if (BuildConfig.DEBUG) Log.d("Gestura", "island $g -> $move")
        when (move) {
            IslandMove.EXPAND -> state.expand(now)
            IslandMove.COLLAPSE -> state.collapse(now)
            IslandMove.OPEN_MAIN -> {
                v.main?.let(::open)
                state.collapse(now)
            }
            IslandMove.OPEN_ALERT -> {
                v.alert?.open?.sendFromIsland(service)
                state.dismissAlert(now)
            }
            IslandMove.DISMISS -> state.dismissAlert(now)
            IslandMove.CLEAR -> {
                // Swiping a peek away clears the notification too, like swiping it in the shade.
                v.alert?.dismiss?.invoke()
                state.dismissAlert(now)
            }
            IslandMove.NONE -> Unit
        }
        changed()
    }

    private fun outside() {
        // Touches in the reply box land outside the card; the box closes itself on real outside taps.
        if (!state.view.expanded || reply.isShown) return
        state.collapse(SystemClock.uptimeMillis())
        changed()
    }

    private fun open(a: IslandActivity) {
        val intent = a.open
        if (intent != null) {
            intent.sendFromIsland(service)
            return
        }
        if (a.priority == IslandPriority.CHARGING) {
            runCatching {
                service.startActivity(Intent(Intent.ACTION_POWER_USAGE_SUMMARY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    private fun geometry(): IslandGeometry {
        val metrics = service.getSystemService(WindowManager::class.java).currentWindowMetrics
        val insets = metrics.windowInsets
        val bounds = metrics.bounds
        val cutout = insets.displayCutout
        val top = cutout?.boundingRectTop?.takeUnless { it.isEmpty }?.let { rect ->
            // The bounding rect can be much larger than the hole (a whole corner on some phones);
            // the cutout's path is the hole itself.
            val path = cutout.cutoutPath?.let { p -> RectF().also { p.computeBounds(it, true) } }
            if (path != null && !path.isEmpty && rect.contains(path.toPixels())) path.toPixels() else rect
        }
        return islandGeometry(
            cutoutTop = top?.let { Box(it.left, it.top, it.right, it.bottom) },
            rotationIsPortrait = bounds.height() >= bounds.width(),
            screenWidth = bounds.width(),
            statusBarHeight = insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top,
            density = service.resources.displayMetrics.density,
            size = GesturePrefs.islandSize(service),
            fit = GesturePrefs.islandFit(service),
        )
    }

    companion object {
        private const val VOLUME_MS = 1800L

        /** The live controller, for debug hooks; null while the service isn't running. */
        @Volatile
        var current: IslandController? = null
    }
}

/**
 * Does this change need the system event listeners restarted? Event switches and the island
 * itself do, and so does a configuration change (null: the dark theme is read on start); the
 * look-and-feel settings (fit, size, volume, widget…) don't.
 */
fun restartsEvents(key: String?): Boolean =
    key == null || key == GesturePrefs.ISLAND_ON || key.startsWith("island_ev_")

private fun RectF.toPixels(): Rect = Rect().also { round(it) }
