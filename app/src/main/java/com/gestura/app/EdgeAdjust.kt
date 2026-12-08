package com.gestura.app

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Height
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Moving and resizing the edge handles right on the screen. The Edge page sets
 * [active]; the service then shows the handles large and draggable, with this
 * card in the middle of the screen to finish.
 */
object EdgeAdjust {
    val active = MutableStateFlow(false)
}

/** The "Adjust edge handles … Done" card shown while [EdgeAdjust] is active. */
class EdgeAdjustCard(private val service: AccessibilityService, private val onDone: () -> Unit) {

    private val windowManager = service.getSystemService(WindowManager::class.java)
    private var view: ComposeView? = null
    private var owner: OverlayLifecycle? = null

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.CENTER }

    val shown get() = view != null

    fun show() {
        if (view != null) return
        val visible = MutableTransitionState(false).apply { targetState = true }
        val lifecycle = OverlayLifecycle()
        val compose = ComposeView(service).apply {
            setContent { GesturaTheme { Card(visible) } }
        }
        lifecycle.attachTo(compose)
        if (runCatching { windowManager.addView(compose, params) }.isFailure) {
            lifecycle.destroy()
            return
        }
        view = compose
        owner = lifecycle
    }

    fun hide() {
        val v = view ?: return
        runCatching { windowManager.removeViewImmediate(v) }
        owner?.destroy()
        view = null
        owner = null
    }

    @Composable
    private fun Card(visible: MutableTransitionState<Boolean>) {
        // Side margins keep the card clear of the handles it is about.
        Box(Modifier.padding(horizontal = 64.dp, vertical = 12.dp)) {
            AnimatedVisibility(visibleState = visible, enter = fadeIn() + scaleIn(initialScale = 0.92f)) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shadowElevation = 8.dp,
                    modifier = Modifier.widthIn(max = 320.dp),
                ) {
                    Column(
                        Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Height,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp),
                        )
                        Text(
                            stringResource(R.string.edge_adjust_title),
                            style = MaterialTheme.typography.titleLarge,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            stringResource(R.string.edge_adjust_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Button(onClick = onDone) { Text(stringResource(R.string.edge_adjust_done)) }
                    }
                }
            }
        }
    }
}
