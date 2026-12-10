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

    fun hide() {
        mainHandler.removeCallbacksAndMessages(null)
        removeTouch()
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
                    if (g != null) IslandUi(state, g, ::onBounds)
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
            val text = c?.let { listOfNotNull(it.text, it.detail).joinToString(", ") }
            if (contentDescription?.toString() != text) contentDescription = text
        }

        fun cancel() {
            mainHandler.removeCallbacks(longPress)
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
                    mainHandler.postDelayed(longPress, longPressMs)
                }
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
