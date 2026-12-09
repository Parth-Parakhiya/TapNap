package com.gestura.app

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.view.View
import android.view.WindowManager

/**
 * "Keep screen on": an invisible 1×1 px window with FLAG_KEEP_SCREEN_ON, so the
 * display doesn't time out while it's shown. It never takes touches or focus.
 * Ends when the user turns it off or the screen goes off (locking, the power
 * button), like a Quick Settings "stay awake" tile.
 */
class KeepAwake(service: AccessibilityService) {
    private val windowManager = service.getSystemService(WindowManager::class.java)
    private val view = View(service).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }
    private val params = WindowManager.LayoutParams(
        1, 1,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    )

    var isOn = false
        private set

    /** Returns false if Android refused the window. */
    fun turnOn(): Boolean {
        if (isOn) return true
        isOn = runCatching { windowManager.addView(view, params) }.isSuccess
        return isOn
    }

    fun turnOff() {
        if (!isOn) return
        runCatching { windowManager.removeViewImmediate(view) }
        isOn = false
    }
}
