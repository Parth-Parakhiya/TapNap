package com.gestura.app

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.OvershootInterpolator
import kotlin.math.hypot

/**
 * A movable button over other apps (Apple's AssistiveTouch, Xiaomi's Quick
 * Ball). Tap, double-tap and long-press each run an action. Drag it anywhere;
 * on release it springs to the nearest side. It fades while not in use.
 */
class FloatingButton(
    private val service: AccessibilityService,
    private val listener: Listener,
) {
    enum class Press { TAP, DOUBLE, LONG }

    interface Listener {
        fun onBubble(press: Press, side: Side)
        fun hasAction(press: Press): Boolean
        fun onBubbleMoved(side: Side, yFraction: Float)
    }

    /** [leftInsetDp]/[rightInsetDp]: room to leave for an edge handle so the button never covers it. */
    data class Config(
        val sizeDp: Int,
        val idleAlpha: Float,
        val side: Side,
        val yFraction: Float,
        val leftInsetDp: Int = 0,
        val rightInsetDp: Int = 0,
    )

    private val windowManager = service.getSystemService(WindowManager::class.java)
    private val view = Bubble()
    private var config: Config? = null
    private var shown = false

    @SuppressLint("RtlHardcoded") // x is measured from the physical left edge
    private val params = WindowManager.LayoutParams(
        1, 1,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
    }

    fun show(config: Config) {
        val sizeChanged = config.sizeDp != this.config?.sizeDp
        val old = this.config
        val moved = config.side != old?.side || config.yFraction != old.yFraction ||
            config.leftInsetDp != old.leftInsetDp || config.rightInsetDp != old.rightInsetDp
        this.config = config
        val px = (config.sizeDp * view.density).toInt()
        params.width = px
        params.height = px
        if (!shown || sizeChanged || moved) place(config.side, config.yFraction)
        if (shown) {
            runCatching { windowManager.updateViewLayout(view, params) }
            view.idle()
            return
        }
        shown = runCatching { windowManager.addView(view, params) }.isSuccess
        if (shown) view.idle()
    }

    fun hide() {
        if (!shown) return
        view.cancel()
        runCatching { windowManager.removeViewImmediate(view) }
        shown = false
    }

    fun relayout() {
        val c = config ?: return
        if (shown) {
            place(c.side, c.yFraction)
            runCatching { windowManager.updateViewLayout(view, params) }
        }
    }

    private fun bounds() = windowManager.currentWindowMetrics.bounds

    private fun margin(side: Side): Int {
        val inset = config?.let { if (side == Side.LEFT) it.leftInsetDp else it.rightInsetDp } ?: 0
        return ((6 + inset) * view.density).toInt()
    }

    /** Middle of the button, in screen pixels from the top (the panel opens beside it). */
    val centerY: Float get() = params.y + params.height / 2f

    private fun place(side: Side, yFraction: Float) {
        val b = bounds()
        params.x = if (side == Side.LEFT) margin(side) else b.width() - params.width - margin(side)
        params.y = (yFraction * b.height()).toInt().coerceIn(0, b.height() - params.height)
    }

    @SuppressLint("ViewConstructor")
    private inner class Bubble : View(service) {
        val density = resources.displayMetrics.density
        private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        private val handler = Handler(Looper.getMainLooper())
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        private var downRawX = 0f
        private var downRawY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false
        private var longFired = false
        private var tapsPending = 0
        private var snap: ValueAnimator? = null

        private val longPress = Runnable {
            if (!dragging && listener.hasAction(Press.LONG)) {
                longFired = true
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                listener.onBubble(Press.LONG, currentSide())
            }
        }
        private val singleTap = Runnable {
            tapsPending = 0
            listener.onBubble(Press.TAP, currentSide())
        }
        private val fade = Runnable {
            animate().alpha(config?.idleAlpha ?: 0.5f).scaleX(1f).scaleY(1f).setDuration(400).start()
        }

        init {
            contentDescription = context.getString(R.string.bubble_label)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        }

        fun currentSide(): Side = if (params.x + params.width / 2 < bounds().width() / 2) Side.LEFT else Side.RIGHT

        fun idle() {
            handler.removeCallbacks(fade)
            animate().cancel()
            alpha = 1f
            handler.postDelayed(fade, IDLE_MS)
        }

        fun cancel() {
            handler.removeCallbacksAndMessages(null)
            snap?.cancel()
            tapsPending = 0
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snap?.cancel()
                    handler.removeCallbacks(fade)
                    animate().alpha(1f).scaleX(0.9f).scaleY(0.9f).setDuration(90).start()
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    dragging = false
                    longFired = false
                    handler.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && hypot(dx, dy) > slop) {
                        dragging = true
                        handler.removeCallbacks(longPress)
                        handler.removeCallbacks(singleTap)
                        tapsPending = 0
                        animate().scaleX(1.08f).scaleY(1.08f).setDuration(120).start()
                    }
                    if (dragging) {
                        params.x = (startX + dx).toInt()
                        params.y = (startY + dy).toInt()
                        runCatching { windowManager.updateViewLayout(this, params) }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(longPress)
                    animate().scaleX(1f).scaleY(1f).setDuration(150).start()
                    when {
                        dragging -> snapToEdge()
                        longFired -> Unit
                        else -> onTap()
                    }
                    handler.postDelayed(fade, IDLE_MS)
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPress)
                    if (dragging) snapToEdge()
                    handler.postDelayed(fade, IDLE_MS)
                }
            }
            return true
        }

        private fun onTap() {
            if (!listener.hasAction(Press.DOUBLE)) {
                listener.onBubble(Press.TAP, currentSide())
                return
            }
            tapsPending++
            if (tapsPending >= 2) {
                handler.removeCallbacks(singleTap)
                tapsPending = 0
                listener.onBubble(Press.DOUBLE, currentSide())
            } else {
                handler.postDelayed(singleTap, ViewConfiguration.getDoubleTapTimeout().toLong() + 40)
            }
        }

        private fun snapToEdge() {
            val b = bounds()
            val side = currentSide()
            val targetX = if (side == Side.LEFT) margin(side) else b.width() - params.width - margin(side)
            params.y = params.y.coerceIn(0, b.height() - params.height)
            snap = ValueAnimator.ofInt(params.x, targetX).apply {
                duration = 320
                interpolator = OvershootInterpolator(1.2f)
                addUpdateListener {
                    params.x = it.animatedValue as Int
                    runCatching { windowManager.updateViewLayout(this@Bubble, params) }
                }
                // Save once it has landed, so saving doesn't move it mid-animation.
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) =
                        listener.onBubbleMoved(side, params.y.toFloat() / b.height())
                })
                start()
            }
        }

        override fun onDraw(canvas: Canvas) {
            val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            val r = width / 2f
            // Outer disc, ring and centre dot in the wallpaper colours.
            paint.style = Paint.Style.FILL
            paint.color = context.getColor(if (dark) android.R.color.system_neutral1_800 else android.R.color.system_neutral1_900)
            paint.alpha = 225
            canvas.drawCircle(r, r, r, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = r * 0.1f
            paint.color = context.getColor(android.R.color.system_accent1_200)
            paint.alpha = 150
            canvas.drawCircle(r, r, r * 0.62f, paint)
            paint.style = Paint.Style.FILL
            paint.alpha = 255
            canvas.drawCircle(r, r, r * 0.36f, paint)
        }

        // TalkBack: tap and long-press as accessibility actions.
        override fun performClick(): Boolean {
            super.performClick()
            listener.onBubble(Press.TAP, currentSide())
            return true
        }

        override fun performLongClick(): Boolean {
            super.performLongClick()
            if (listener.hasAction(Press.LONG)) listener.onBubble(Press.LONG, currentSide())
            return true
        }

        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.isClickable = true
            info.isLongClickable = listener.hasAction(Press.LONG)
        }
    }

    companion object {
        const val IDLE_MS = 2500L
    }
}
