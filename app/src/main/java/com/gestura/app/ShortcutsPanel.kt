package com.gestura.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.Layout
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
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.roundToInt

/** Where a gesture came from: the edge [side] (null: no side) and height [y] in screen pixels. */
data class PanelAnchor(val side: Side?, val y: Float? = null)

/**
 * The shortcuts panel: a card that springs out of the edge it was opened from,
 * level with the thumb. Toggles (flashlight, Do Not Disturb…) flip in place and
 * keep it open; Wi-Fi, Bluetooth and the like show their state and open
 * Android's controls; recent apps, apps and actions run and close it. Tapping
 * outside or Back closes it.
 */
class ShortcutsPanel(
    private val service: GesturaService,
    /** On, off, or null if it has no state to show. */
    private val stateOf: (TapAction) -> Boolean?,
    private val onPick: (PanelItem) -> Unit,
    private val onToggle: (TapAction) -> Unit,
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

    /**
     * @param side the edge to open on, or null for the middle of the screen
     * @param y the thumb's height in screen pixels, or null for the middle
     * @param recents packages for the Recent row, most recent first
     */
    fun open(side: Side?, y: Float?, recents: List<String>): Boolean {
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
        val content = PanelContent(
            toggles = items.mapNotNull { (it as? PanelItem.Action)?.action?.takeIf { a -> a.isPill } },
            recents = recents.map { PanelItem.App(it) },
            shortcuts = items.filterNot { it is PanelItem.Action && it.action.isPill },
            columns = GesturePrefs.int(service, GesturePrefs.PANEL_COLUMNS).coerceIn(2, 6),
            labels = GesturePrefs.on(service, GesturePrefs.PANEL_LABELS),
        )
        visible = MutableTransitionState(false).apply { targetState = true }

        val lifecycle = OverlayLifecycle()
        val frame = Root(service)
        val compose = ComposeView(service).apply {
            setContent {
                GesturaTheme { Panel(content, PanelAnchor(side, y), blur) }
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
        handler.postDelayed({ remove() }, 220)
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

    private class PanelContent(
        val toggles: List<TapAction>,
        val recents: List<PanelItem.App>,
        val shortcuts: List<PanelItem>,
        val columns: Int,
        val labels: Boolean,
    ) {
        val isEmpty get() = toggles.isEmpty() && recents.isEmpty() && shortcuts.isEmpty()
    }

    @Composable
    private fun Panel(content: PanelContent, anchor: PanelAnchor, blurred: Boolean) {
        val scheme = MaterialTheme.colorScheme
        val noRipple = remember { MutableInteractionSource() }
        Box(Modifier.fillMaxSize()) {
            AnimatedVisibility(visibleState = visible, enter = fadeIn(tween(180)), exit = fadeOut(tween(180))) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(scheme.scrim.copy(alpha = if (blurred) 0.2f else 0.36f))
                        .clickable(interactionSource = noRipple, indication = null) { close() },
                )
            }
            // Grows out of the edge, at the thumb.
            val origin = TransformOrigin(
                pivotFractionX = when (anchor.side) {
                    Side.LEFT -> 0f
                    Side.RIGHT -> 1f
                    null -> 0.5f
                },
                pivotFractionY = 0.5f,
            )
            AnchoredAt(anchor) {
                AnimatedVisibility(
                    visibleState = visible,
                    enter = scaleIn(
                        spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow),
                        initialScale = 0.6f,
                        transformOrigin = origin,
                    ) + fadeIn(tween(140)),
                    exit = scaleOut(tween(180), targetScale = 0.8f, transformOrigin = origin) + fadeOut(tween(160)),
                ) {
                    Card(content)
                }
            }
        }
    }

    /**
     * Places its content beside [anchor]'s edge, centred on its height but kept
     * clear of the status and navigation bars.
     */
    @Composable
    private fun AnchoredAt(anchor: PanelAnchor, content: @Composable () -> Unit) {
        val insets = WindowInsets.safeDrawing
        Layout(content, Modifier.fillMaxSize()) { measurables, constraints ->
            val edge = 8.dp.roundToPx()
            val top = max(insets.getTop(this), 28.dp.roundToPx()) + edge
            val bottom = max(insets.getBottom(this), 28.dp.roundToPx()) + edge
            val w = constraints.maxWidth
            val h = constraints.maxHeight
            val placeables = measurables.map {
                it.measure(Constraints(maxWidth = w - 2 * edge, maxHeight = max(0, h - top - bottom)))
            }
            layout(w, h) {
                placeables.forEach { p ->
                    val x = when (anchor.side) {
                        Side.LEFT -> edge
                        Side.RIGHT -> w - p.width - edge
                        null -> (w - p.width) / 2
                    }
                    val wanted = anchor.y?.let { (it - p.height / 2f).roundToInt() } ?: ((h - p.height) / 2)
                    p.place(x, wanted.coerceIn(top, max(top, h - bottom - p.height)))
                }
            }
        }
    }

    @Composable
    private fun Card(content: PanelContent) {
        val scheme = MaterialTheme.colorScheme
        val tileWidth = 76.dp
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = scheme.surfaceContainer,
            shadowElevation = 6.dp,
            modifier = Modifier.width(tileWidth * content.columns + 24.dp),
        ) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.panel_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 8.dp),
                    )
                    IconButton(
                        onClick = {
                            remove()
                            service.openSettings(Feature.PANEL)
                        },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Edit,
                            contentDescription = stringResource(R.string.panel_edit),
                            modifier = Modifier.size(18.dp),
                            tint = scheme.onSurfaceVariant,
                        )
                    }
                }
                if (content.isEmpty) {
                    Text(
                        stringResource(R.string.panel_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(8.dp),
                    )
                }
                if (content.toggles.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Toggles(content.toggles, content.labels)
                }
                if (content.recents.isNotEmpty()) {
                    SectionLabel(stringResource(R.string.panel_recent))
                    Grid(content.recents, content.columns, content.labels, tileWidth)
                }
                if (content.shortcuts.isNotEmpty()) {
                    if (content.recents.isNotEmpty() || content.toggles.isNotEmpty()) {
                        SectionLabel(stringResource(R.string.panel_items))
                    }
                    Grid(content.shortcuts, content.columns, content.labels, tileWidth)
                }
            }
        }
    }

    @Composable
    private fun SectionLabel(text: String) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 2.dp),
        )
    }

    @Composable
    private fun Grid(items: List<PanelItem>, columns: Int, labels: Boolean, tileWidth: androidx.compose.ui.unit.Dp) {
        items.chunked(columns).forEach { row ->
            Row { row.forEach { item -> Tile(item, labels, tileWidth) } }
        }
    }

    /**
     * Quick Settings–style pills, two to a row, showing their state live. Toggles flip in
     * place; the rest (Wi-Fi…) open Android's controls and close the panel.
     */
    @Composable
    private fun Toggles(toggles: List<TapAction>, labels: Boolean) {
        val states = remember { mutableStateMapOf<TapAction, Boolean?>().apply { toggles.forEach { put(it, stateOf(it)) } } }
        // Some switch a moment later (the torch), or from elsewhere (Quick Settings): keep up.
        LaunchedEffect(toggles) {
            while (true) {
                toggles.forEach { states[it] = stateOf(it) }
                delay(STATE_POLL_MS)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 4.dp)) {
            toggles.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { action ->
                        TogglePill(action, states[action], labels, Modifier.weight(1f)) {
                            if (action.isToggle) {
                                onToggle(action)
                                states[action] = stateOf(action)
                            } else {
                                pick(PanelItem.Action(action))
                            }
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }

    @Composable
    private fun TogglePill(action: TapAction, state: Boolean?, labels: Boolean, modifier: Modifier, flip: () -> Unit) {
        val scheme = MaterialTheme.colorScheme
        val on = state == true
        val background by animateColorAsState(if (on) scheme.primary else scheme.surfaceContainerHighest, label = "pill")
        val foreground by animateColorAsState(if (on) scheme.onPrimary else scheme.onSurface, label = "pillText")
        val label = stringResource(action.tileLabel)
        val stateText = stringResource(if (on) R.string.g_on else R.string.g_off)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = modifier
                .height(56.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(background)
                .then(
                    if (action.isToggle) Modifier.toggleable(value = on, role = Role.Switch) { flip() }
                    else Modifier.clickable(role = Role.Button) { flip() },
                )
                .padding(horizontal = 14.dp)
                .semantics {
                    contentDescription = label
                    if (!action.isToggle && state != null) {
                        stateDescription = stateText
                    }
                },
        ) {
            Icon(action.icon, contentDescription = null, tint = foreground, modifier = Modifier.size(22.dp))
            if (labels) {
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge,
                        color = foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (state != null) {
                        Text(
                            stateText,
                            style = MaterialTheme.typography.labelSmall,
                            color = foreground.copy(alpha = 0.75f),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun Tile(item: PanelItem, labels: Boolean, width: androidx.compose.ui.unit.Dp) {
        val scheme = MaterialTheme.colorScheme
        val context = LocalContext.current
        val label = when (item) {
            is PanelItem.Action -> stringResource(item.action.tileLabel)
            is PanelItem.App -> remember(item) { appLabel(context, item.packageName) }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .width(width)
                .clip(RoundedCornerShape(20.dp))
                .clickable(role = Role.Button) { pick(item) }
                .padding(vertical = 8.dp)
                .semantics(mergeDescendants = true) { contentDescription = label },
        ) {
            when (item) {
                is PanelItem.Action -> Box(
                    Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(scheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(item.action.icon, contentDescription = null, tint = scheme.onSurfaceVariant)
                }
                is PanelItem.App -> {
                    val px = with(LocalDensity.current) { 52.dp.roundToPx() }
                    val bitmap = remember(item) { InstalledApps.icon(context, item.packageName, px) }
                    if (bitmap != null) {
                        Image(bitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.size(52.dp))
                    } else {
                        Box(
                            Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(scheme.surfaceContainerHighest),
                            contentAlignment = Alignment.Center,
                        ) { Icon(TapAction.OPEN_APP.icon, contentDescription = null, tint = scheme.onSurfaceVariant) }
                    }
                }
            }
            if (labels) {
                Spacer(Modifier.height(6.dp))
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }

    companion object {
        private const val STATE_POLL_MS = 400L

        fun appLabel(context: Context, packageName: String): String = runCatching {
            val pm = context.packageManager
            pm.getApplicationInfo(packageName, 0).loadLabel(pm).toString()
        }.getOrDefault(packageName)
    }
}
