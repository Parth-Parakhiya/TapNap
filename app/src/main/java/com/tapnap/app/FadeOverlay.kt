package com.tapnap.app

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator

/**
 * A quick fade to black before the screen turns off, so locking feels like a
 * built-in gesture rather than an abrupt cut. The window ignores touches.
 */
class FadeOverlay(service: AccessibilityService) {

    private val windowManager = service.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val view = View(service).apply {
        setBackgroundColor(Color.BLACK)
        // Visual effect only: keep it out of the accessibility tree.
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }
    private var shown = false

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
    }

    /** Fades in, then runs [onBlack]. The overlay removes itself shortly after. */
    fun play(onBlack: () -> Unit) {
        hide()
        view.alpha = 0f
        shown = runCatching { windowManager.addView(view, params) }.isSuccess
        if (!shown) {
            onBlack() // no fade possible right now; still lock
            return
        }
        view.animate()
            .alpha(1f)
            .setDuration(DURATION_MS)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction(onBlack)
            .start()
        handler.postDelayed({ hide() }, DURATION_MS + LINGER_MS)
    }

    fun hide() {
        handler.removeCallbacksAndMessages(null)
        if (!shown) return
        view.animate().cancel()
        runCatching { windowManager.removeViewImmediate(view) }
        shown = false
    }

    private companion object {
        const val DURATION_MS = 170L
        const val LINGER_MS = 900L
    }
}
