package com.gestura.app

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.gestura.app.island.IslandAlert
import com.gestura.app.island.IslandContent
import com.gestura.app.island.routeHud

/**
 * A small pill at the top of the screen confirming what a gesture did
 * ("Do Not Disturb on", brightness level…), styled like Android's own
 * pop-ups. Never takes touches.
 */
class Hud(
    private val service: AccessibilityService,
    /** While the island is on, it takes these messages instead (see [routeHud]). */
    private val router: () -> ((IslandAlert) -> Boolean)? = { null },
) {

    private data class Message(val icon: ImageVector, val text: String, val progress: Float?)

    private val windowManager = service.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var view: ComposeView? = null
    private var owner: OverlayLifecycle? = null
    private var message by mutableStateOf<Message?>(null)
    private var visible = MutableTransitionState(false)

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
    }

    /** [key]: a newer message with the same key replaces the older one in the island. */
    fun show(icon: ImageVector, text: String, progress: Float? = null, durationMs: Long = 1600, key: String = "hud") {
        // Island alerts last at least 2 s, like its own system alerts.
        val alert = IslandAlert(key, IslandContent(icon, text, progress = progress), maxOf(durationMs, 2000))
        if (routeHud(router(), alert)) return
        message = Message(icon, text, progress)
        if (view == null && !attach()) return
        visible.targetState = true
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ visible.targetState = false }, durationMs)
        handler.postDelayed({ detach() }, durationMs + 600)
    }

    private fun attach(): Boolean {
        val density = service.resources.displayMetrics.density
        val top = windowManager.currentWindowMetrics.windowInsets
            .getInsets(android.view.WindowInsets.Type.statusBars()).top
        params.y = top + (4 * density).toInt()
        visible = MutableTransitionState(false)
        val lifecycle = OverlayLifecycle()
        val compose = ComposeView(service).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setContent { GesturaTheme { HudContent() } }
        }
        lifecycle.attachTo(compose)
        val ok = runCatching { windowManager.addView(compose, params) }.isSuccess
        if (!ok) {
            lifecycle.destroy()
            return false
        }
        view = compose
        owner = lifecycle
        return true
    }

    @androidx.compose.runtime.Composable
    private fun HudContent() {
        val m = message ?: return
        // Padding so the shadow isn't clipped by the window edge.
        Box(Modifier.padding(12.dp)) {
            AnimatedVisibility(
                visibleState = visible,
                enter = fadeIn() + scaleIn(initialScale = 0.9f) + slideInVertically { -it / 3 },
                exit = fadeOut() + slideOutVertically { -it / 3 },
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shadowElevation = 6.dp,
                ) {
                    Row(
                        Modifier.padding(start = 16.dp, end = 20.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            m.icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(m.text, style = MaterialTheme.typography.labelLarge)
                            m.progress?.let { p ->
                                Spacer(Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { p },
                                    modifier = Modifier.width(160.dp),
                                    drawStopIndicator = {},
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    fun hide() {
        handler.removeCallbacksAndMessages(null)
        detach()
    }

    private fun detach() {
        val v = view ?: return
        runCatching { windowManager.removeViewImmediate(v) }
        owner?.destroy()
        view = null
        owner = null
        visible.targetState = false
    }
}
