package com.tapnap.app

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager

/**
 * A 1x1 px invisible window with FLAG_WATCH_OUTSIDE_TOUCH. Android sends it
 * ACTION_OUTSIDE whenever a finger goes down anywhere else on screen, without
 * blocking or consuming that touch (and without revealing where it landed).
 * The service shows it only on the surfaces where double-tap is active.
 */
class TouchWatcher(
    service: AccessibilityService,
    private val onTouchDown: () -> Unit,
) {
    private val windowManager = service.getSystemService(WindowManager::class.java)
    private var shown = false

    @SuppressLint("ClickableViewAccessibility")
    private val view = View(service).apply {
        // Invisible helper window: keep it out of the accessibility tree.
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) onTouchDown()
            false
        }
    }

    private val params = WindowManager.LayoutParams(
        1, 1,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
    }

    fun show() {
        if (shown) return
        windowManager.addView(view, params)
        shown = true
    }

    fun hide() {
        if (!shown) return
        windowManager.removeViewImmediate(view)
        shown = false
    }
}
