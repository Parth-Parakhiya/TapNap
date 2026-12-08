package com.gestura.app

import android.accessibilityservice.AccessibilityService
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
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

    /** Runs once when the current fade ends or is cancelled; null when none is pending. */
    private var pendingBlack: (() -> Unit)? = null

    /**
     * Fades in, then runs [onBlack] exactly once: when the fade finishes, or
     * straight away if it is cancelled (screen off, service teardown, another
     * fade). Returns false, without calling [onBlack], if the overlay can't be
     * shown; the caller should then lock without a fade.
     */
    fun play(onBlack: () -> Unit): Boolean {
        hide()
        view.alpha = 0f
        shown = runCatching { windowManager.addView(view, params) }.isSuccess
        if (!shown) return false
        pendingBlack = onBlack
        view.animate()
            .alpha(1f)
            .setDuration(DURATION_MS)
            .setInterpolator(DecelerateInterpolator())
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = runPending()
                override fun onAnimationCancel(animation: Animator) = runPending()
            })
            .start()
        handler.postDelayed({ hide() }, DURATION_MS + LINGER_MS)
        return true
    }

    private fun runPending() {
        val block = pendingBlack ?: return
        pendingBlack = null
        block()
    }

    fun hide() {
        handler.removeCallbacksAndMessages(null)
        view.animate().cancel() // triggers onAnimationCancel -> any pending lock still runs
        runPending()
        view.animate().setListener(null)
        if (!shown) return
        runCatching { windowManager.removeViewImmediate(view) }
        shown = false
    }

    private companion object {
        const val DURATION_MS = 170L
        const val LINGER_MS = 900L
    }
}
