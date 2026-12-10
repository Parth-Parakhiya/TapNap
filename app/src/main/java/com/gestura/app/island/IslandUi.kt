package com.gestura.app.island

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.roundToInt

/** True while the "Fit to camera" sheet is open: the island outlines where it thinks the camera is. */
object IslandFitPreview {
    val active = mutableStateOf(false)
}

/** How tall the expanded card is below the compact pill's band. */
internal val EXPANDED_BODY = 96.dp

private val ICON_BOX = 24.dp
private val INNER_GAP = 8.dp

/** Material 3 Expressive-like spatial spring for size, position and corners. */
private val spatial = spring<Int>(dampingRatio = 0.8f, stiffness = 380f)

/** Fast effects spring for content fades. */
private fun <T> effects() = spring<T>(stiffness = 1500f)

private sealed interface Mode {
    data object Idle : Mode
    /** [activity]: a live activity shows icon + text only; its detail is for the expanded card. */
    data class Compact(val content: IslandContent, val key: String, val activity: Boolean) : Mode
    data class Expanded(val activity: IslandActivity) : Mode
}

private fun modeOf(view: IslandState.View): Mode = when {
    view.expanded && view.main != null -> Mode.Expanded(view.main)
    view.alert != null -> Mode.Compact(view.alert.content, "alert:" + view.alert.key, activity = false)
    view.main != null -> Mode.Compact(view.main.content.copy(detail = null), "activity:" + view.main.key, activity = true)
    else -> Mode.Idle
}

/** Leading side shows the icon (and the title when there is a detail); trailing shows the rest. */
private fun IslandContent.title(): String? = if (detail != null) text else null
private fun IslandContent.trailing(): String = detail ?: text

/**
 * The island, drawn in a full-width window whose top-left is the screen's top-left. The pill's
 * on-screen bounds go to [onPillBounds] so the touch window can follow it (null when idle).
 */
@Composable
internal fun IslandUi(view: IslandState.View, geo: IslandGeometry, input: IslandInput, onPillBounds: (Box?) -> Unit) {
    val density = LocalDensity.current
    fun Dp.px() = with(density) { roundToPx() }
    val mode = modeOf(view)
    val style = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    fun textWidth(s: String, st: TextStyle = style) = measurer.measure(s, st, maxLines = 1).size.width

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screenW = constraints.maxWidth
        val h = geo.compactHeight
        val gap = if (geo.hasCutout) geo.idleWidth else INNER_GAP.px()
        val pad = max(INNER_GAP.px(), (h - ICON_BOX.px()) / 2)

        // Targets for this state, in px; the spring animates toward them.
        var left: Int
        var top: Int
        var width: Int
        var height: Int
        var radius: Int
        var leadW = 0
        when (mode) {
            Mode.Idle -> {
                width = geo.idleWidth
                height = if (geo.hasCutout) geo.idleHeight else 0
                left = geo.centerX - width / 2
                top = geo.centerY - height / 2
                radius = height / 2
            }
            is Mode.Compact -> {
                val c = mode.content
                leadW = max(geo.slot, pad + ICON_BOX.px() + (c.title()?.let { INNER_GAP.px() + textWidth(it) } ?: 0) + INNER_GAP.px())
                val trailW = max(geo.slot, INNER_GAP.px() + textWidth(c.trailing()) + pad)
                width = (leadW + gap + trailW).coerceAtMost(geo.maxWidth)
                height = h
                left = (geo.centerX - gap / 2 - leadW).coerceAtLeast(0)
                top = geo.centerY - h / 2
                radius = h / 2
            }
            is Mode.Expanded -> {
                width = geo.maxWidth
                height = h + EXPANDED_BODY.px()
                val edge = 16.dp.px()
                left = (geo.centerX - width / 2).coerceIn(edge, max(edge, screenW - width - edge))
                top = geo.centerY - h / 2
                radius = 28.dp.px()
            }
        }
        val aLeft by animateIntAsState(left, spatial, label = "left")
        val aTop by animateIntAsState(top, spatial, label = "top")
        val aWidth by animateIntAsState(width, spatial, label = "width")
        val aHeight by animateIntAsState(height, spatial, label = "height")
        val aRadius by animateIntAsState(radius, spatial, label = "radius")

        LaunchedEffect(mode is Mode.Idle) { if (mode is Mode.Idle) onPillBounds(null) }

        val dark = MaterialTheme.colorScheme
        Box(
            Modifier
                .offset { IntOffset(aLeft, aTop) }
                .size(with(density) { aWidth.toDp() }, with(density) { aHeight.toDp() })
                .clip(RoundedCornerShape(with(density) { aRadius.toDp() }))
                .background(Color.Black)
                .onGloballyPositioned {
                    if (mode is Mode.Idle) return@onGloballyPositioned
                    val r = it.boundsInWindow()
                    onPillBounds(Box(r.left.roundToInt(), r.top.roundToInt(), r.right.roundToInt(), r.bottom.roundToInt()))
                },
        ) {
            AnimatedContent(
                targetState = mode,
                contentKey = {
                    when (it) {
                        Mode.Idle -> "idle"
                        is Mode.Compact -> it.key
                        is Mode.Expanded -> "expanded:" + it.activity.key
                    }
                },
                transitionSpec = { fadeIn(effects()) togetherWith fadeOut(effects()) },
                label = "island-content",
            ) { m ->
                when (m) {
                    Mode.Idle -> Box(Modifier.fillMaxSize())
                    is Mode.Compact -> CompactContent(m.content, with(density) { pad.toDp() }, with(density) { (leadW + gap).toDp() })
                    is Mode.Expanded -> ExpandedContent(m.activity.content, with(density) { h.toDp() })
                }
            }
        }

        if (IslandFitPreview.active.value && geo.hasCutout) {
            Box(
                Modifier
                    .offset { IntOffset(geo.centerX - geo.idleWidth / 2, geo.centerY - geo.idleHeight / 2) }
                    .size(with(density) { geo.idleWidth.toDp() }, with(density) { geo.idleHeight.toDp() })
                    .border(2.dp, dark.primary, RoundedCornerShape(50)),
            )
        }

        // The second activity, as a detached circle beside the pill.
        val second = view.second?.takeIf { mode is Mode.Compact && view.alert == null }
        AnimatedVisibility(
            visible = second != null,
            enter = scaleIn(spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium)) + fadeIn(effects()),
            exit = scaleOut(effects()) + fadeOut(effects()),
            modifier = Modifier.offset { IntOffset(aLeft + aWidth + geo.slot / 2, aTop) },
        ) {
            val c = (second ?: view.second)?.content
            Box(
                Modifier.size(with(density) { h.toDp() }).clip(CircleShape).background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                c?.icon?.let { Icon(it, null, tint = c.accentColor(dark.primary), modifier = Modifier.size(18.dp)) }
            }
        }
    }
}

private fun IslandContent.accentColor(fallback: Color): Color = accent?.let { Color(it) } ?: fallback

@Composable
private fun IconWithRing(c: IslandContent, box: Dp, icon: Dp) {
    val tint = c.accentColor(MaterialTheme.colorScheme.primary)
    Box(Modifier.size(box), contentAlignment = Alignment.Center) {
        c.progress?.let { p ->
            CircularProgressIndicator(
                progress = { p.coerceIn(0f, 1f) },
                modifier = Modifier.size(box),
                color = tint,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                strokeWidth = box / 10,
                gapSize = 0.dp,
            )
        }
        c.icon?.let { Icon(it, contentDescription = null, tint = tint, modifier = Modifier.size(icon)) }
    }
}

@Composable
private fun CompactContent(c: IslandContent, pad: Dp, trailingStart: Dp) {
    val style = MaterialTheme.typography.labelLarge
    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier.align(Alignment.CenterStart).padding(start = pad),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconWithRing(c, ICON_BOX, if (c.progress != null) 14.dp else 18.dp)
            c.title()?.let {
                Spacer(Modifier.width(INNER_GAP))
                Text(it, style = style, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
            }
        }
        Text(
            c.trailing(),
            style = style,
            color = if (c.detail != null) c.accentColor(MaterialTheme.colorScheme.primary) else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // Hugs the right edge, like the icon hugs the left.
            modifier = Modifier.align(Alignment.CenterEnd).padding(start = trailingStart + INNER_GAP, end = pad),
        )
    }
}

@Composable
private fun ExpandedContent(c: IslandContent, band: Dp) {
    Column(Modifier.fillMaxSize().padding(top = band)) {
        Row(
            Modifier.fillMaxWidth().weight(1f).padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start,
        ) {
            IconWithRing(c, 56.dp, 26.dp)
            Spacer(Modifier.width(16.dp))
            Column {
                Text(c.text, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                c.detail?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.padding(bottom = 8.dp))
    }
}
