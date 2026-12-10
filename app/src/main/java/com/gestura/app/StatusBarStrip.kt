package com.gestura.app

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager

/**
 * Invisible strip over the status bar while an app is in front. Taps go to
 * [onTap] (the service counts double/triple taps and passes single taps
 * through to whatever is underneath); a downward swipe opens the shade,
 * just like the real status bar. With brightness sliding on, a sideways
 * drag goes to [slide].
 */
class StatusBarStrip(
    service: AccessibilityService,
    private val onTap: (x: Float, y: Float) -> Unit,
    private val onSwipeDown: (twoFingers: Boolean) -> Unit,
    private val slide: Slide,
    /** Called each time the strip's window is added, so overlays that must stay above it can re-add. */
    private val onAttached: () -> Unit = {},
) {
    interface Slide {
        fun enabled(): Boolean

        /** Returns false if brightness can't be changed right now. */
        fun begin(): Boolean
        fun update(fractionOfWidth: Float)
        fun end()
    }

    private val windowManager = service.getSystemService(WindowManager::class.java)
    private val view = TouchStrip(service)
    private var shown = false

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        1,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
    }

    val isShown: Boolean get() = shown

    // WindowManager can throw during unbind or display changes; a crash here
    // would make Android switch the accessibility service off.
    fun show(heightPx: Int) {
        if (shown) {
            if (params.height != heightPx) {
                params.height = heightPx
                runCatching { windowManager.updateViewLayout(view, params) }
            }
            return
        }
        params.height = heightPx
        shown = runCatching { windowManager.addView(view, params) }.isSuccess
        if (shown) onAttached()
    }

    fun hide() {
        if (!shown) return
        runCatching { windowManager.removeViewImmediate(view) }
        shown = false
    }

    @SuppressLint("ViewConstructor")
    private inner class TouchStrip(context: Context) : View(context) {
        init {
            // Invisible gesture strip: keep it out of the accessibility tree.
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }

        private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        private var downX = 0f
        private var downY = 0f
        private var maxPointers = 1
        private var decided = false
        private var sliding = false
        private var slideOn = false

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    maxPointers = 1
                    decided = false
                    sliding = false
                    slideOn = slide.enabled()
                }
                MotionEvent.ACTION_POINTER_DOWN ->
                    maxPointers = maxOf(maxPointers, event.pointerCount)
                MotionEvent.ACTION_MOVE -> when {
                    sliding -> slide.update((event.rawX - downX) / width.coerceAtLeast(1))
                    !decided -> {
                        val kind = StripGesture.classify(
                            event.rawX - downX, event.rawY - downY, slop, ended = false, slideEnabled = slideOn,
                        )
                        when (kind) {
                            StripGesture.Kind.SWIPE_DOWN -> {
                                decided = true
                                onSwipeDown(maxPointers >= 2)
                            }
                            StripGesture.Kind.SLIDE -> {
                                decided = true
                                sliding = slide.begin()
                                if (sliding) {
                                    // Start from here, so the level doesn't jump by the slop.
                                    downX = event.rawX
                                }
                            }
                            StripGesture.Kind.OTHER -> decided = true
                            else -> Unit
                        }
                    }
                }
                MotionEvent.ACTION_UP -> if (sliding) {
                    sliding = false
                    slide.end()
                } else if (!decided) {
                    val kind = StripGesture.classify(
                        event.rawX - downX, event.rawY - downY, slop, ended = true, slideEnabled = slideOn,
                    )
                    if (kind == StripGesture.Kind.TAP && maxPointers == 1) onTap(downX, downY)
                    if (kind == StripGesture.Kind.SWIPE_DOWN) onSwipeDown(maxPointers >= 2)
                }
                MotionEvent.ACTION_CANCEL -> if (sliding) {
                    sliding = false
                    slide.end()
                }
            }
            return true
        }
    }
}
