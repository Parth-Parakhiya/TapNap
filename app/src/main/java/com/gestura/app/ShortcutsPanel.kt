package com.gestura.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Samsung-style edge panel / AssistiveTouch-style menu: the user's favourite
 * apps and actions in a card that slides in from the side it was opened from.
 * Tapping outside, Back, or any item closes it.
 */
class ShortcutsPanel(
    private val service: GesturaService,
    private val isActive: (TapAction) -> Boolean,
    private val onPick: (PanelItem) -> Unit,
    private val onClosed: () -> Unit,
) {
    private val windowManager = service.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var root: FrameLayout? = null
    private var owner: OverlayLifecycle? = null
    private var visible = MutableTransitionState(false)

    val isOpen: Boolean get() = root != null

    @SuppressLint("ViewConstructor")
    private inner class Root(context: Context) : FrameLayout(context) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP) close()
                return true
            }
            return super.dispatchKeyEvent(event)
        }
    }

    fun open(side: Side?): Boolean {
        if (root != null) return true
        val blur = GesturePrefs.on(service, GesturePrefs.PANEL_BLUR) && windowManager.isCrossWindowBlurEnabled
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                (if (blur) WindowManager.LayoutParams.FLAG_BLUR_BEHIND else 0),
            PixelFormat.TRANSLUCENT,
        ).apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
            if (blur) blurBehindRadius = (24 * service.resources.displayMetrics.density).toInt()
        }

        val items = GesturePrefs.panelItems(service)
        val columns = GesturePrefs.int(service, GesturePrefs.PANEL_COLUMNS).coerceIn(2, 6)
        val labels = GesturePrefs.on(service, GesturePrefs.PANEL_LABELS)
        visible = MutableTransitionState(false).apply { targetState = true }

        val lifecycle = OverlayLifecycle()
        val frame = Root(service)
        val compose = ComposeView(service).apply {
            setContent {
                GesturaTheme {
                    PanelContent(items, columns, labels, side, blur)
                }
            }
        }
        frame.addView(compose)
        lifecycle.attachTo(frame)
        lifecycle.attachTo(compose)
        if (runCatching { windowManager.addView(frame, params) }.isFailure) {
            lifecycle.destroy()
            return false
        }
        root = frame
        owner = lifecycle
        frame.requestFocus()
        return true
    }

    /** Animates out, then removes the window. */
    fun close() {
        if (root == null) return
        visible.targetState = false
        handler.postDelayed({ remove() }, 260)
    }

    fun remove() {
        handler.removeCallbacksAndMessages(null)
        val r = root ?: return
        runCatching { windowManager.removeViewImmediate(r) }
        owner?.destroy()
        root = null
        owner = null
        onClosed()
    }

    private fun pick(item: PanelItem) {
        // Remove the panel first so a screenshot or app launch doesn't include it.
        remove()
        handler.postDelayed({ onPick(item) }, 120)
    }

    @Composable
    private fun PanelContent(items: List<PanelItem>, columns: Int, labels: Boolean, side: Side?, blurred: Boolean) {
        val scheme = MaterialTheme.colorScheme
        val noRipple = remember { MutableInteractionSource() }
        Box(Modifier.fillMaxSize()) {
            AnimatedVisibility(visibleState = visible, enter = fadeIn(), exit = fadeOut()) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(scheme.scrim.copy(alpha = if (blurred) 0.25f else 0.45f))
                        .clickable(interactionSource = noRipple, indication = null) { close() },
                )
            }
            val alignment = when (side) {
                Side.LEFT -> Alignment.CenterStart
                Side.RIGHT -> Alignment.CenterEnd
                null -> Alignment.Center
            }
            AnimatedVisibility(
                visibleState = visible,
                modifier = Modifier
                    .align(alignment)
                    .padding(horizontal = 12.dp),
                enter = when (side) {
                    Side.LEFT -> slideInHorizontally { -it } + fadeIn()
                    Side.RIGHT -> slideInHorizontally { it } + fadeIn()
                    null -> scaleIn(initialScale = 0.85f) + fadeIn()
                },
                exit = when (side) {
                    Side.LEFT -> slideOutHorizontally { -it } + fadeOut()
                    Side.RIGHT -> slideOutHorizontally { it } + fadeOut()
                    null -> scaleOut(targetScale = 0.85f) + fadeOut()
                },
            ) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = scheme.surfaceContainer,
                    shadowElevation = 8.dp,
                    modifier = Modifier.widthIn(max = (columns * 84 + 32).dp),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.panel_title),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 8.dp, end = 16.dp),
                            )
                            IconButton(onClick = {
                                remove()
                                service.openSettings(Feature.PANEL)
                            }) {
                                Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.panel_edit))
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        if (items.isEmpty()) {
                            Text(
                                stringResource(R.string.panel_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(8.dp),
                            )
                        }
                        items.chunked(columns).forEach { row ->
                            Row(horizontalArrangement = Arrangement.Start) {
                                row.forEach { item -> PanelTile(item, labels) }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun PanelTile(item: PanelItem, labels: Boolean) {
        val scheme = MaterialTheme.colorScheme
        val context = LocalContext.current
        val label = when (item) {
            is PanelItem.Action -> stringResource(item.action.tileLabel)
            is PanelItem.App -> remember(item) { appLabel(context, item.packageName) }
        }
        val active = item is PanelItem.Action && item.action.isToggle && isActive(item.action)
        val state = if (item is PanelItem.Action && item.action.isToggle) {
            stringResource(if (active) R.string.g_on else R.string.g_off)
        } else {
            null
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .width(84.dp)
                .clip(RoundedCornerShape(20.dp))
                .clickable(role = Role.Button) { pick(item) }
                .padding(vertical = 10.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = label
                    if (state != null) stateDescription = state
                },
        ) {
            Box(
                Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(if (active) scheme.primary else scheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                when (item) {
                    is PanelItem.Action -> Icon(
                        item.action.icon,
                        contentDescription = null,
                        tint = if (active) scheme.onPrimary else scheme.onSurfaceVariant,
                    )
                    is PanelItem.App -> {
                        val px = with(LocalDensity.current) { 44.dp.roundToPx() }
                        val bitmap = remember(item) { InstalledApps.icon(context, item.packageName, px) }
                        if (bitmap != null) {
                            Image(bitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.size(44.dp))
                        } else {
                            Icon(TapAction.OPEN_APP.icon, contentDescription = null)
                        }
                    }
                }
            }
            if (labels) {
                Spacer(Modifier.height(6.dp))
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }

    companion object {
        fun appLabel(context: Context, packageName: String): String = runCatching {
            val pm = context.packageManager
            pm.getApplicationInfo(packageName, 0).loadLabel(pm).toString()
        }.getOrDefault(packageName)
    }
}
