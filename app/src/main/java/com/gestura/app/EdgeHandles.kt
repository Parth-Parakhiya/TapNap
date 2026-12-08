package com.gestura.app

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

        /** Live feedback while a finger is on a handle. */
        fun onEdgeDown(side: Side)

        /**
         * @param y finger height on screen
         * @param pull how far in, where 1 is far enough to count as a swipe
         * @param move the swipe it would be if let go now, or null for a slide along the edge
         */
        fun onEdgeDrag(side: Side, y: Float, pull: Float, move: EdgeMove?)
        fun onEdgeRelease(side: Side)

        /** The user moved or resized a handle in adjust mode. */
        fun onEdgeAdjusted(side: Side, positionPermille: Int, lengthDp: Int)
    }

    /** Where one handle sits: its centre (thousandths of the screen height) and its length. */
    data class Span(val positionPermille: Int, val lengthDp: Int)

    /**
     * [left]/[right] null = no handle on that side. [editing] shows the handles
     * large and draggable instead of reacting to gestures.
     */
    data class Config(
        val left: Span?,
        val right: Span?,
        val widthDp: Int,
        val style: HandleStyle,
        val holdSides: Set<Side>,
        val editing: Boolean = false,
    ) {
        fun span(side: Side) = if (side == Side.LEFT) left else right
    }

    private val windowManager = service.getSystemService(WindowManager::class.java)
    private val handles = Side.entries.associateWith { Handle(it) }
    private var config: Config? = null

    fun show(config: Config) {
        val changed = config != this.config
        this.config = config
        handles.forEach { (side, handle) ->
            if (config.span(side) != null) handle.show(changed) else handle.hide()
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

        // Adjust mode: the handle's span in window pixels, and what the finger is doing to it.
        private var spanTop = 0f
        private var spanBottom = 0f
        private var drag = Drag.NONE
        private var dragOffset = 0f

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
            val span = c.span(side) ?: return
            val bounds = windowManager.currentWindowMetrics.bounds
            val length = min(span.lengthDp * density, bounds.height() * 0.9f).toInt()
            val center = bounds.height() * span.positionPermille / 1000f
            val top = (center - length / 2f).toInt().coerceIn(0, bounds.height() - length)
            if (c.editing) {
                // The whole edge, wide enough to grab easily; the handle is drawn inside it.
                params.width = (EDIT_WIDTH_DP * density).toInt()
                params.height = bounds.height()
                params.y = 0
                if (drag == Drag.NONE) {
                    spanTop = top.toFloat()
                    spanBottom = (top + length).toFloat()
                }
            } else {
                params.width = (c.widthDp * density).toInt()
                params.height = length
                params.y = top
            }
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
            if (config?.editing == true) {
                systemGestureExclusionRects = emptyList()
            } else {
                exclusion.set(0, 0, width, height)
                systemGestureExclusionRects = exclusions
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (config?.editing == true) return adjust(event)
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
                    listener.onEdgeDown(side)
                }
                MotionEvent.ACTION_MOVE -> if (!consumed) {
                    pull = (inward / minSwipe).coerceIn(0f, 1f)
                    // Which swipe this is heading for: judge the direction as if it had gone far enough.
                    val heading = if (inward > slop) {
                        (EdgeGesture.classify(maxOf(inward, minSwipe), dy, slop, minSwipe) as? EdgeGesture.Result.Move)
                            ?.move?.takeIf { it in INWARD }
                    } else {
                        null
                    }
                    listener.onEdgeDrag(side, event.rawY, inward / minSwipe, heading)
                    if (!crossed && inward >= minSwipe && abs(dy) <= inward * 2.5f) {
                        crossed = true
                        listener.onEdgeThreshold()
                    }
                    if (crossed && config?.holdSides?.contains(side) == true &&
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

        /** Adjust mode: drag the handle to move it, or one of its ends to resize it. */
        private fun adjust(event: MotionEvent): Boolean {
            val y = event.y
            val minLength = MIN_LENGTH_DP * density
            val maxLength = GesturePrefs.MAX_EXCLUSION_DP * density
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val grab = GRAB_DP * density
                    drag = when {
                        abs(y - spanTop) <= grab -> Drag.TOP
                        abs(y - spanBottom) <= grab -> Drag.BOTTOM
                        else -> Drag.MOVE
                    }
                    if (drag == Drag.MOVE && (y < spanTop || y > spanBottom)) {
                        // Pressed off the handle: bring it under the finger.
                        val half = (spanBottom - spanTop) / 2
                        spanTop = y - half
                        spanBottom = y + half
                    }
                    dragOffset = y - spanTop
                    listener.onEdgeThreshold()
                }
                MotionEvent.ACTION_MOVE -> {
                    val h = height.toFloat()
                    when (drag) {
                        Drag.MOVE -> {
                            val length = spanBottom - spanTop
                            spanTop = (y - dragOffset).coerceIn(0f, h - length)
                            spanBottom = spanTop + length
                        }
                        Drag.TOP -> spanTop = y.coerceIn(
                            maxOf(0f, spanBottom - maxLength),
                            spanBottom - minLength,
                        )
                        Drag.BOTTOM -> spanBottom = y.coerceIn(
                            spanTop + minLength,
                            minOf(h, spanTop + maxLength),
                        )
                        Drag.NONE -> Unit
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (drag != Drag.NONE && height > 0) {
                        val center = (spanTop + spanBottom) / 2
                        listener.onEdgeAdjusted(
                            side,
                            (center / height * 1000).toInt().coerceIn(0, 1000),
                            ((spanBottom - spanTop) / density).toInt(),
                        )
                    }
                    drag = Drag.NONE
                }
            }
            pressed = drag != Drag.NONE
            invalidate()
            return true
        }

        private fun settle() {
            pressed = false
            pull = 0f
            invalidate()
            listener.onEdgeRelease(side)
        }

        override fun onDraw(canvas: Canvas) {
            val c = config ?: return
            val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            if (c.editing) return drawEditing(canvas, dark)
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

        /** Adjust mode: a faint track along the edge, the handle in the accent colour, and grips on its ends. */
        private fun drawEditing(canvas: Canvas, dark: Boolean) {
            val accent = context.getColor(if (dark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600)
            val thickness = (if (pressed) 10f else 8f) * density
            // Far enough in that the round grips aren't cut off by a curved screen edge.
            val inset = 14 * density
            val left = if (side == Side.LEFT) inset else width - inset - thickness
            // Track.
            paint.color = accent
            paint.alpha = 50
            val track = 2 * density
            val trackX = left + thickness / 2 - track / 2
            pill.set(trackX, 0f, trackX + track, height.toFloat())
            canvas.drawRoundRect(pill, track, track, paint)
            // Handle.
            paint.alpha = 255
            pill.set(left, spanTop, left + thickness, spanBottom)
            canvas.drawRoundRect(pill, thickness, thickness, paint)
            // Grips at both ends.
            val r = 7 * density
            val cx = left + thickness / 2
            paint.color = context.getColor(if (dark) android.R.color.system_neutral1_900 else android.R.color.white)
            canvas.drawCircle(cx, spanTop, r, paint)
            canvas.drawCircle(cx, spanBottom, r, paint)
            paint.color = accent
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.5f * density
            canvas.drawCircle(cx, spanTop, r, paint)
            canvas.drawCircle(cx, spanBottom, r, paint)
            paint.style = Paint.Style.FILL
        }
    }

    private enum class Drag { NONE, MOVE, TOP, BOTTOM }

    companion object {
        const val HOLD_MS = 380L
        private const val EDIT_WIDTH_DP = 44
        private const val MIN_LENGTH_DP = 64
        private const val GRAB_DP = 28
        private val INWARD = setOf(EdgeMove.SWIPE_IN, EdgeMove.SWIPE_IN_UP, EdgeMove.SWIPE_IN_DOWN)
    }
}
