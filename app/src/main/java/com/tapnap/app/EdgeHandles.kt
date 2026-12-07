package com.tapnap.app

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/**
 * Thin handles on the left and/or right edge of the screen (Samsung's One Hand
 * Operation+, Sony's Side Sense). Each handle tells swipes in (straight, up,
 * down, and hold) and slides along the edge apart; taps are handed to the
 * service, which passes them through to the app or counts a double tap.
 *
 * With gesture navigation the handle keeps Android's back swipe off its own
 * length only (Android caps that at 200 dp per edge).
 */
class EdgeHandles(
    private val service: AccessibilityService,
    private val listener: Listener,
) {
    interface Listener {
        fun onEdgeMove(side: Side, move: EdgeMove)
        fun onEdgeTap(side: Side, x: Float, y: Float)
        fun onEdgeThreshold()
    }

    data class Config(
        val left: Boolean,
        val right: Boolean,
        val positionPercent: Int,
        val lengthDp: Int,
        val widthDp: Int,
        val style: HandleStyle,
        val holdEnabled: Boolean,
    )

    private val windowManager = service.getSystemService(WindowManager::class.java)
    private val handles = Side.entries.associateWith { Handle(it) }
    private var config: Config? = null

    fun show(config: Config) {
        val changed = config != this.config
        this.config = config
        handles.forEach { (side, handle) ->
            val wanted = if (side == Side.LEFT) config.left else config.right
            if (wanted) handle.show(changed) else handle.hide()
        }
    }

    /** Re-measure after rotation or a display change. */
    fun relayout() {
        handles.values.forEach { if (it.shown) it.show(force = true) }
    }

    fun hide() = handles.values.forEach { it.hide() }

    fun hide(side: Side) = handles[side]?.hide()

    // Physical left/right edges on purpose (not start/end): the handle sits on that side of the glass.
    @SuppressLint("ViewConstructor", "RtlHardcoded")
    private inner class Handle(private val side: Side) : View(service) {
        var shown = false
            private set

        private val density = resources.displayMetrics.density
        private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        private val minSwipe = 40 * density
        private val handler = Handler(Looper.getMainLooper())
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val pill = RectF()
        private val exclusion = Rect()
        private val exclusions = listOf(exclusion)

        private var downX = 0f
        private var downY = 0f
        private var anchorX = 0f
        private var anchorY = 0f
        private var pull = 0f
        private var pressed = false
        private var crossed = false
        private var consumed = false

        private val params = WindowManager.LayoutParams(
            1, 1,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or if (side == Side.LEFT) Gravity.LEFT else Gravity.RIGHT
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
        }

        private val hold = Runnable {
            if (pressed && crossed && !consumed) {
                consumed = true
                listener.onEdgeMove(side, EdgeMove.SWIPE_IN_HOLD)
                settle()
            }
        }

        init {
            // Invisible gesture area: keep it out of the accessibility tree.
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }

        fun show(force: Boolean) {
            val c = config ?: return
            val bounds = windowManager.currentWindowMetrics.bounds
            val length = min(c.lengthDp * density, bounds.height() * 0.9f).toInt()
            val width = (c.widthDp * density).toInt()
            val center = bounds.height() * c.positionPercent / 100f
            params.width = width
            params.height = length
            params.y = (center - length / 2f).toInt().coerceIn(0, bounds.height() - length)
            if (shown) {
                if (force) runCatching { windowManager.updateViewLayout(this, params) }
                invalidate()
                return
            }
            shown = runCatching { windowManager.addView(this, params) }.isSuccess
        }

        fun hide() {
            if (!shown) return
            handler.removeCallbacksAndMessages(null)
            runCatching { windowManager.removeViewImmediate(this) }
            shown = false
            pressed = false
            pull = 0f
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            // Keep Android's back swipe off this handle (gesture navigation).
            exclusion.set(0, 0, width, height)
            systemGestureExclusionRects = exclusions
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val inward = if (side == Side.LEFT) event.rawX - downX else downX - event.rawX
            val dy = event.rawY - downY
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    anchorX = downX
                    anchorY = downY
                    pressed = true
                    crossed = false
                    consumed = false
                    pull = 0f
                    invalidate()
                }
                MotionEvent.ACTION_MOVE -> if (!consumed) {
                    pull = (inward / minSwipe).coerceIn(0f, 1f)
                    if (!crossed && inward >= minSwipe && abs(dy) <= inward * 2.5f) {
                        crossed = true
                        listener.onEdgeThreshold()
                    }
                    if (crossed && config?.holdEnabled == true &&
                        (hypot(event.rawX - anchorX, event.rawY - anchorY) > slop || !handler.hasCallbacks(hold))
                    ) {
                        anchorX = event.rawX
                        anchorY = event.rawY
                        handler.removeCallbacks(hold)
                        handler.postDelayed(hold, HOLD_MS)
                    }
                    invalidate()
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(hold)
                    if (!consumed) {
                        when (val r = EdgeGesture.classify(inward, dy, slop, minSwipe)) {
                            EdgeGesture.Result.Tap -> listener.onEdgeTap(side, downX, downY)
                            is EdgeGesture.Result.Move -> listener.onEdgeMove(side, r.move)
                            EdgeGesture.Result.Nothing -> Unit
                        }
                    }
                    settle()
                }
                MotionEvent.ACTION_CANCEL -> {
                    // e.g. Android's back gesture took over.
                    handler.removeCallbacks(hold)
                    settle()
                }
            }
            return true
        }

        private fun settle() {
            pressed = false
            pull = 0f
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val c = config ?: return
            val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            val baseAlpha = when (c.style) {
                HandleStyle.HIDDEN -> 0f
                HandleStyle.SUBTLE -> 0.35f
                HandleStyle.VISIBLE -> 0.75f
            }
            val alpha = if (pressed) maxOf(baseAlpha, 0.5f + 0.45f * pull) else baseAlpha
            if (alpha <= 0f) return
            paint.color = context.getColor(
                if (pressed || c.style == HandleStyle.VISIBLE) {
                    if (dark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600
                } else {
                    if (dark) android.R.color.system_neutral1_100 else android.R.color.system_neutral1_700
                },
            )
            paint.alpha = (alpha * 255).toInt()
            val thickness = (if (c.style == HandleStyle.VISIBLE) 5f else 4f) * density + pull * 4 * density
            val inset = 3 * density + pull * 3 * density
            val vPad = height * 0.12f
            if (side == Side.LEFT) {
                pill.set(inset, vPad, inset + thickness, height - vPad)
            } else {
                pill.set(width - inset - thickness, vPad, width - inset, height - vPad)
            }
            canvas.drawRoundRect(pill, thickness, thickness, paint)
        }
    }

    companion object {
        const val HOLD_MS = 380L
    }
}
