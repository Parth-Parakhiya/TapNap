package com.gestura.app.island

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.gestura.app.OverlayLifecycle
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Shared between the touch window and the cards: what can be touched and what is being touched. */
class IslandInput {
    val targets = HitTargets()
    /** The button under the finger, drawn pressed. */
    var pressed by mutableStateOf<String?>(null)
    /** The seek bar being dragged and where to (0..1). */
    var seeking by mutableStateOf<Pair<String, Float>?>(null)
    /** The widget's view, drawn in the widget card. */
    var widget by mutableStateOf<View?>(null)
}

/**
 * Two windows: a full-width one that only draws (never takes a touch), and a small invisible
 * one kept exactly over the pill that does take touches. So the island never blocks anything
 * outside its own shape, and a tap outside it while expanded comes in as [onOutside].
 */
class IslandOverlay(
    private val service: AccessibilityService,
    private val onGesture: (IslandGesture) -> Unit,
    private val onOutside: () -> Unit,
) {
    private val windowManager = service.getSystemService(WindowManager::class.java)
    // Not "handler": inside TouchView that name would mean View.getHandler(), which is null while detached.
    private val mainHandler = Handler(Looper.getMainLooper())

    private var state by mutableStateOf(IslandState.View(null, null, null, false))
    private var geo by mutableStateOf<IslandGeometry?>(null)
    private var haptics = true
    private val input = IslandInput()

    private var drawView: ComposeView? = null
    private var owner: OverlayLifecycle? = null
    private val touch = TouchView(service)
    private var touchShown = false
    private var bounds: Box? = null

    private val drawParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        1,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
        title = "GesturaIsland"
    }

    private val touchParams = WindowManager.LayoutParams(
        1,
        1,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
        title = "GesturaIslandTouch"
    }

    val isShown: Boolean get() = drawView != null

    // WindowManager can throw during unbind or display changes; a crash here would make
    // Android switch the accessibility service off, so every call is wrapped.
    fun show(view: IslandState.View, geo: IslandGeometry, haptics: Boolean) {
        this.haptics = haptics
        this.state = view
        this.geo = geo
        touch.describe(view)
        val height = windowHeight(geo)
        val v = drawView
        if (v == null) {
            drawParams.height = height
            attach()
        } else if (drawParams.height != height) {
            drawParams.height = height
            runCatching { windowManager.updateViewLayout(v, drawParams) }
        }
    }

    fun setWidget(v: View?) {
        input.widget = v
    }

    fun hide() {
        mainHandler.removeCallbacksAndMessages(null)
        removeTouch()
        input.targets.clear()
        input.pressed = null
        input.seeking = null
        val v = drawView ?: return
        runCatching { windowManager.removeViewImmediate(v) }
        owner?.destroy()
        drawView = null
        owner = null
        bounds = null
    }

    /** Puts the touch window back on top, e.g. after the status bar strip was added above it. */
    fun raise() {
        if (!touchShown) return
        runCatching { windowManager.removeViewImmediate(touch) }
        touchShown = runCatching { windowManager.addView(touch, touchParams) }.isSuccess
    }

    private fun windowHeight(g: IslandGeometry): Int {
        val d = service.resources.displayMetrics.density
        val cardBottom = g.centerY - g.compactHeight / 2 + g.compactHeight + (EXPANDED_BODY.value * d).roundToInt()
        return cardBottom + (32 * d).roundToInt()
    }

    private fun attach() {
        val lifecycle = OverlayLifecycle()
        val compose = ComposeView(service).apply {
            // TalkBack reads the touch window instead (one node, with a live region).
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(lifecycle))
            setContent {
                MaterialTheme(colorScheme = dynamicDarkColorScheme(service)) {
                    val g = geo
                    if (g != null) IslandUi(state, g, input, ::onBounds)
                }
            }
        }
        lifecycle.attachTo(compose)
        if (runCatching { windowManager.addView(compose, drawParams) }.isSuccess) {
            drawView = compose
            owner = lifecycle
        } else {
            lifecycle.destroy()
        }
    }

    private fun onBounds(b: Box?) {
        if (drawView == null) return
        if (b == null) {
            bounds = null
            removeTouch()
            return
        }
        val old = bounds
        if (old != null && touchShown &&
            kotlin.math.abs(old.left - b.left) < 1 && kotlin.math.abs(old.top - b.top) < 1 &&
            kotlin.math.abs(old.right - b.right) < 1 && kotlin.math.abs(old.bottom - b.bottom) < 1
        ) return
        bounds = b
        touchParams.x = b.left
        touchParams.y = b.top
        touchParams.width = b.width.coerceAtLeast(1)
        touchParams.height = b.height.coerceAtLeast(1)
        if (touchShown) {
            runCatching { windowManager.updateViewLayout(touch, touchParams) }
        } else {
            touchShown = runCatching { windowManager.addView(touch, touchParams) }.isSuccess
        }
    }

    private fun removeTouch() {
        touch.cancel()
        if (!touchShown) return
        runCatching { windowManager.removeViewImmediate(touch) }
        touchShown = false
    }

    private fun haptic(constant: Int) {
        if (haptics) touch.performHapticFeedback(constant)
    }

    @SuppressLint("ViewConstructor")
    private inner class TouchView(context: Context) : View(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        private val targetSlop = (8 * context.resources.displayMetrics.density).roundToInt()
        private var target: HitTargets.Target? = null
        private var actions: List<IslandAction> = emptyList()
        private val actionIds = IntArray(4) { generateViewId() }
        private val longPressMs = ViewConfiguration.getLongPressTimeout().toLong()
        private var downX = 0f
        private var downY = 0f
        private var downAt = 0L
        private var maxTravel = 0f
        private var longFired = false
        private val longPress = Runnable {
            longFired = true
            haptic(HapticFeedbackConstants.LONG_PRESS)
            onGesture(IslandGesture.LONG_PRESS)
        }

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
            isClickable = true
            isLongClickable = true
        }

        fun describe(view: IslandState.View) {
            val c = when {
                view.alert != null -> view.alert.content
                else -> view.main?.content
            }
            val text = c?.let { listOfNotNull(it.app, it.text, it.detail).distinct().joinToString(", ") }
                ?: if (view.widget) context.getString(com.gestura.app.R.string.island_widget) else null
            if (contentDescription?.toString() != text) contentDescription = text
            actions = c?.actions.orEmpty().take(actionIds.size)
        }

        fun cancel() {
            mainHandler.removeCallbacks(longPress)
            target = null
            input.pressed = null
            input.seeking = null
        }

        // The card's buttons, for TalkBack and switch access (the card itself isn't in the tree).
        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            actions.forEachIndexed { i, a -> info.addAction(AccessibilityNodeInfo.AccessibilityAction(actionIds[i], a.label)) }
        }

        override fun performAccessibilityAction(action: Int, arguments: android.os.Bundle?): Boolean {
            val i = actionIds.indexOf(action)
            if (i in actions.indices) {
                actions[i].run()
                onGesture(IslandGesture.NONE)
                return true
            }
            return super.performAccessibilityAction(action, arguments)
        }

        /** A touch that started on a card button or seek bar; true if it was one. */
        private fun targetTouch(event: MotionEvent): Boolean {
            val t = target ?: return false
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> when (t) {
                    is HitTargets.Button ->
                        if (hypot(event.rawX - downX, event.rawY - downY) > slop) input.pressed = null
                    is HitTargets.Seek -> {
                        val f = seekFraction(event.rawX, t.box)
                        input.seeking = t.id to f
                        if (t.live) t.onSeek(f)
                    }
                    is HitTargets.Forward -> t.onEvent(event)
                }
                MotionEvent.ACTION_UP -> {
                    when (t) {
                        is HitTargets.Button -> if (input.pressed == t.id) {
                            haptic(HapticFeedbackConstants.CLOCK_TICK)
                            t.run()
                        }
                        is HitTargets.Seek -> {
                            haptic(HapticFeedbackConstants.GESTURE_END)
                            t.onSeek(seekFraction(event.rawX, t.box))
                        }
                        is HitTargets.Forward -> t.onEvent(event)
                    }
                    target = null
                    input.pressed = null
                    input.seeking = null
                    onGesture(IslandGesture.NONE) // keeps an open card open
                }
                MotionEvent.ACTION_CANCEL -> {
                    (t as? HitTargets.Forward)?.onEvent?.invoke(event)
                    target = null
                    input.pressed = null
                    input.seeking = null
                }
            }
            return true
        }

        // Accessibility services activate the island through these.
        override fun performClick(): Boolean {
            super.performClick()
            onGesture(IslandGesture.TAP)
            return true
        }

        override fun performLongClick(): Boolean {
            onGesture(IslandGesture.LONG_PRESS)
            return true
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_OUTSIDE -> onOutside()
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    downAt = event.eventTime
                    maxTravel = 0f
                    longFired = false
                    target = input.targets.hit(event.rawX, event.rawY, targetSlop)
                    when (val t = target) {
                        is HitTargets.Button -> input.pressed = t.id
                        is HitTargets.Seek -> input.seeking = t.id to seekFraction(event.rawX, t.box)
                        is HitTargets.Forward -> t.onEvent(event)
                        null -> mainHandler.postDelayed(longPress, longPressMs)
                    }
                }
                else -> if (targetTouch(event)) return true
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    maxTravel = maxOf(maxTravel, hypot(event.rawX - downX, event.rawY - downY))
                    if (maxTravel > slop) mainHandler.removeCallbacks(longPress)
                }
                MotionEvent.ACTION_UP -> {
                    mainHandler.removeCallbacks(longPress)
                    if (!longFired) {
                        val dx = event.rawX - downX
                        val dy = event.rawY - downY
                        maxTravel = maxOf(maxTravel, hypot(dx, dy))
                        val g = classify(dx, dy, event.eventTime - downAt, maxTravel, slop, longPressMs)
                        when (g) {
                            IslandGesture.NONE -> Unit
                            IslandGesture.TAP -> {
                                haptic(HapticFeedbackConstants.CLOCK_TICK)
                                onGesture(g)
                            }
                            else -> {
                                haptic(HapticFeedbackConstants.GESTURE_END)
                                onGesture(g)
                            }
                        }
                    }
                }
                MotionEvent.ACTION_CANCEL -> mainHandler.removeCallbacks(longPress)
            }
            return true
        }
    }
}
