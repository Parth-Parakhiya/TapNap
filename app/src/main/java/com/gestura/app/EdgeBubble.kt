package com.gestura.app

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import kotlin.math.min

/**
 * The bubble that follows a swipe in from an edge handle, like Android's back arrow.
 * It shows the icon of the action the swipe will run, fills in once the swipe has gone
 * far enough, and pops away when the action runs (or slides back if the swipe is let go
 * early). A thin, full-height strip along the edge that never takes touches.
 */
class EdgeBubble(private val service: AccessibilityService) {

    private val windowManager = service.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var view: ComposeView? = null
    private var owner: OverlayLifecycle? = null
    private var attachedSide: Side? = null

    private var side by mutableStateOf(Side.RIGHT)
    private var y by mutableFloatStateOf(0f)
    private var pull by mutableFloatStateOf(0f)
    private var icon by mutableStateOf<ImageVector?>(null)
    private var armed by mutableStateOf(false)
    private var shown by mutableStateOf(false)
    private var fired by mutableStateOf(false)

    private val params = WindowManager.LayoutParams(
        1, WindowManager.LayoutParams.MATCH_PARENT,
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

    /** A finger went down on a handle: get the window ready so the first frame isn't late. */
    fun prepare(side: Side) {
        handler.removeCallbacksAndMessages(null)
        if (view != null && attachedSide != side) detach()
        if (view == null && !attach(side)) return
        this.side = side
        fired = false
        armed = false
        pull = 0f
        shown = false
    }

    /**
     * The finger moved.
     * @param pull how far in, where 1 is far enough to run the action
     * @param icon what will run, or null to hide the bubble (e.g. a slide along the edge)
     */
    fun drag(y: Float, pull: Float, icon: ImageVector?) {
        if (view == null) return
        this.y = y
        this.pull = pull
        if (icon != null) this.icon = icon
        armed = pull >= 1f && icon != null
        shown = icon != null && pull > 0.05f
    }

    /** The action ran: show its icon and let [release] pop the bubble away. */
    fun fire(icon: ImageVector?) {
        if (view == null) return
        if (icon != null) this.icon = icon
        fired = true
        armed = true
        shown = true
    }

    /** The finger lifted (or the gesture ended): animate out, then remove the window. */
    fun release() {
        if (view == null) return
        shown = false
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ detach() }, LINGER_MS)
    }

    fun hide() {
        handler.removeCallbacksAndMessages(null)
        detach()
    }

    @SuppressLint("RtlHardcoded") // the physical edge of the glass
    private fun attach(side: Side): Boolean {
        val density = service.resources.displayMetrics.density
        params.width = (STRIP_DP * density).toInt()
        params.gravity = Gravity.TOP or if (side == Side.LEFT) Gravity.LEFT else Gravity.RIGHT
        val lifecycle = OverlayLifecycle()
        val compose = ComposeView(service).apply {
            // Purely visual; TalkBack users get the action's own feedback.
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            setContent { GesturaTheme { Bubble() } }
        }
        lifecycle.attachTo(compose)
        if (runCatching { windowManager.addView(compose, params) }.isFailure) {
            lifecycle.destroy()
            return false
        }
        view = compose
        owner = lifecycle
        attachedSide = side
        return true
    }

    private fun detach() {
        val v = view ?: return
        runCatching { windowManager.removeViewImmediate(v) }
        owner?.destroy()
        view = null
        owner = null
        attachedSide = null
        shown = false
        fired = false
    }

    @Composable
    private fun Bubble() {
        val scheme = MaterialTheme.colorScheme
        // Follows the finger closely, eases out when let go.
        val appear by animateFloatAsState(
            if (shown) 1f else 0f,
            if (shown) tween(90) else tween(if (fired) 260 else 200),
            label = "appear",
        )
        val travel by animateFloatAsState(
            if (shown || fired) min(pull, 1f) + 0.25f * (min(pull, 1.8f) - 1f).coerceAtLeast(0f) else 0f,
            spring(stiffness = Spring.StiffnessHigh),
            label = "travel",
        )
        val fill by animateFloatAsState(
            if (armed) 1f else 0f,
            spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
            label = "fill",
        )
        val painter = icon?.let { rememberVectorPainter(it) }
        Canvas(Modifier.fillMaxSize()) {
            if (appear <= 0.01f && !shown) return@Canvas
            val r = 22.dp.toPx()
            // From tucked behind the edge to fully out.
            val distance = -r + (r + 30.dp.toPx()) * travel
            val cx = if (side == Side.LEFT) distance else size.width - distance
            val cy = y.coerceIn(r, size.height - r)
            // A firing bubble grows a little as it fades; one let go early just shrinks back.
            val pop = if (fired) 1f + 0.25f * (1f - appear) else 0.85f + 0.15f * appear
            val k = (0.9f + 0.1f * fill) * pop
            val container = lerp(scheme.surfaceContainerHighest, scheme.primary, fill)
            val content = lerp(scheme.onSurfaceVariant, scheme.onPrimary, fill)
            scale(k, Offset(cx, cy)) {
                drawCircle(Color.Black.copy(alpha = 0.14f * appear), r + 1.5.dp.toPx(), Offset(cx, cy + 1.5.dp.toPx()))
                drawCircle(container.copy(alpha = appear), r, Offset(cx, cy))
                if (painter != null) {
                    val s = 22.dp.toPx()
                    translate(cx - s / 2, cy - s / 2) {
                        with(painter) { draw(Size(s, s), alpha = appear, colorFilter = ColorFilter.tint(content)) }
                    }
                }
            }
        }
    }

    private companion object {
        const val STRIP_DP = 96
        const val LINGER_MS = 500L
    }
}
