package com.gestura.app.island

import android.appwidget.AppWidgetHostView
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Bundle
import android.os.SystemClock
import android.util.SizeF
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay

/** True while the "Fit to camera" sheet is open: the island outlines where it thinks the camera is. */
object IslandFitPreview {
    val active = mutableStateOf(false)
}

/** The tallest expanded card body below the compact pill's band; the window is sized for it. */
internal val EXPANDED_BODY = MAX_CARD_BODY_DP.dp

/** The widget card's body: as tall as any card gets. */
private val WIDGET_BODY = EXPANDED_BODY

private val ICON_BOX = 24.dp
private val INNER_GAP = 8.dp
private val BARS_WIDTH = 22.dp
private val LEVEL_WIDTH = 104.dp

/** Material 3 Expressive-like spatial spring for size, position and corners. */
private val spatial = spring<Int>(dampingRatio = 0.8f, stiffness = 380f)

/** Fast effects spring for content fades. */
private fun <T> effects() = spring<T>(stiffness = 1500f)

private const val GREEN = 0xFF6DD58C.toInt()

private sealed interface Mode {
    data object Idle : Mode
    /** [activity]: a live activity shows its short form only; the rest is for the expanded card. */
    data class Compact(val content: IslandContent, val key: String, val activity: Boolean) : Mode
    data class Expanded(val content: IslandContent, val key: String) : Mode
    data object Widget : Mode
}

private fun modeOf(view: IslandState.View): Mode = when {
    view.expanded && view.widgetOpen -> Mode.Widget
    view.expanded && view.alert?.expandable == true -> Mode.Expanded(view.alert.content, "peek:" + view.alert.key)
    view.expanded && view.main != null -> Mode.Expanded(view.main.content, "activity:" + view.main.key)
    view.alert != null -> Mode.Compact(view.alert.content, "alert:" + view.alert.key, activity = false)
    view.main != null -> Mode.Compact(view.main.content, "activity:" + view.main.key, activity = true)
    else -> Mode.Idle
}

/** What the compact pill shows on the far side of the camera. */
private sealed interface Trailing {
    data class Words(val text: String, val accent: Boolean) : Trailing
    data class Ticking(val base: Long, val countDown: Boolean) : Trailing
    data class Bars(val playing: Boolean) : Trailing
    /** A level bar the finger can drag (volume). */
    data class Level(val fraction: Float, val set: (Float) -> Unit) : Trailing
}

/** Leading side: the picture or icon, plus a title for plain alerts with a detail. */
private class Compact(val title: String?, val trailing: Trailing)

private fun compactOf(c: IslandContent, activity: Boolean): Compact = when (val l = c.live) {
    is LiveDetail.Media -> Compact(null, Trailing.Bars(l.playing))
    is LiveDetail.Clock -> Compact(null, l.base?.let { Trailing.Ticking(it, l.countDown) } ?: Trailing.Words(c.text, false))
    is LiveDetail.Call ->
        if (!l.incoming && l.base != null) Compact(null, Trailing.Ticking(l.base, false)) else Compact(null, Trailing.Words(c.text, false))
    is LiveDetail.Navigation -> Compact(null, Trailing.Words(c.text, true))
    is LiveDetail.Progress ->
        Compact(null, Trailing.Words(l.fraction?.let { "${(it * 100).roundToInt()}%" } ?: c.text, true))
    is LiveDetail.Charging -> Compact(null, Trailing.Words(c.text, true))
    is LiveDetail.Volume -> Compact(null, Trailing.Level(l.fraction, l.set))
    null -> when {
        activity -> Compact(null, Trailing.Words(c.text, false))
        c.detail != null -> Compact(c.text, Trailing.Words(c.detail, c.image == null))
        else -> Compact(null, Trailing.Words(c.text, false))
    }
}

/** A clock's text at a given moment; count-downs round up so "0:01" shows until the very end. */
private fun clockText(base: Long, countDown: Boolean, now: Long): String {
    val ms = clockMs(base, countDown, now)
    return formatClock(if (countDown && ms > 0) ms + 999 else ms)
}

private val Tabular = TextStyle(fontFeatureSettings = "tnum")

/**
 * The island, drawn in a full-width window whose top-left is the screen's top-left. The pill's
 * on-screen bounds go to [onPillBounds] so the touch window can follow it (null when idle).
 * Buttons and seek bars register themselves in [input] so the touch window can find them.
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
        var card = Color.Black
        when (mode) {
            Mode.Idle -> {
                width = geo.idleWidth
                height = if (geo.hasCutout) geo.idleHeight else 0
                left = geo.centerX - width / 2
                top = geo.centerY - height / 2
                radius = height / 2
            }
            is Mode.Compact -> {
                val spec = compactOf(mode.content, mode.activity)
                leadW = max(geo.slot, pad + ICON_BOX.px() + (spec.title?.let { INNER_GAP.px() + textWidth(it) } ?: 0) + INNER_GAP.px())
                val trailContent = when (val t = spec.trailing) {
                    is Trailing.Words -> textWidth(t.text)
                    // Digits are tabular, so a zeroed copy measures every value the clock will show.
                    is Trailing.Ticking -> textWidth(
                        clockText(t.base, t.countDown, System.currentTimeMillis()).replace(Regex("\\d"), "0"),
                        style.merge(Tabular),
                    ) + 2.dp.px()
                    is Trailing.Bars -> BARS_WIDTH.px()
                    is Trailing.Level -> LEVEL_WIDTH.px()
                }
                val trailW = max(geo.slot, INNER_GAP.px() + trailContent + pad)
                width = (leadW + gap + trailW).coerceAtMost(geo.maxWidth)
                height = h
                left = (geo.centerX - gap / 2 - leadW).coerceAtLeast(0)
                top = geo.centerY - h / 2
                radius = h / 2
            }
            Mode.Widget -> {
                width = geo.maxWidth
                height = h + WIDGET_BODY.px()
                val edge = 16.dp.px()
                left = (geo.centerX - width / 2).coerceIn(edge, max(edge, screenW - width - edge))
                top = geo.centerY - h / 2
                radius = 32.dp.px()
                card = MaterialTheme.colorScheme.surfaceContainer
            }
            is Mode.Expanded -> {
                width = geo.maxWidth
                height = h + cardBodyDp(mode.content).dp.px()
                val edge = 16.dp.px()
                left = (geo.centerX - width / 2).coerceIn(edge, max(edge, screenW - width - edge))
                top = geo.centerY - h / 2
                radius = 32.dp.px()
                card = cardColor(mode.content, MaterialTheme.colorScheme.surfaceContainer)
            }
        }
        val aLeft by animateIntAsState(left, spatial, label = "left")
        val aTop by animateIntAsState(top, spatial, label = "top")
        val aWidth by animateIntAsState(width, spatial, label = "width")
        val aHeight by animateIntAsState(height, spatial, label = "height")
        val aRadius by animateIntAsState(radius, spatial, label = "radius")
        val aCard by animateColorAsState(card, spring(stiffness = 380f), label = "card")

        // Idle, the island takes touches only when a widget is set (a tap opens it), over the
        // camera's shape or, with no cutout to wrap, a small area around where the pill grows.
        val idleTouch = if (view.widget) {
            val w = max(geo.idleWidth, 72.dp.px())
            val ih = max(geo.idleHeight, h)
            Box(geo.centerX - w / 2, max(0, geo.centerY - ih / 2), geo.centerX + w / 2, max(0, geo.centerY - ih / 2) + ih)
        } else {
            null
        }
        LaunchedEffect(mode is Mode.Idle, idleTouch) { if (mode is Mode.Idle) onPillBounds(idleTouch) }

        val scheme = MaterialTheme.colorScheme
        Box(
            Modifier
                .offset { IntOffset(aLeft, aTop) }
                .size(with(density) { aWidth.toDp() }, with(density) { aHeight.toDp() })
                .clip(RoundedCornerShape(with(density) { aRadius.toDp() }))
                .background(aCard)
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
                        Mode.Widget -> "widget"
                        is Mode.Compact -> it.key
                        is Mode.Expanded -> "expanded:" + it.key
                    }
                },
                transitionSpec = { fadeIn(effects()) togetherWith fadeOut(effects()) },
                label = "island-content",
            ) { m ->
                // Content blurs in and out while the shape morphs, like Pixel's own surfaces.
                val blur by transition.animateDp(label = "blur") { if (it == EnterExitState.Visible) 0.dp else 12.dp }
                Box(Modifier.fillMaxSize().blur(blur)) {
                    when (m) {
                        Mode.Idle -> Unit
                        Mode.Widget -> WidgetCard(input, with(density) { h.toDp() })
                        is Mode.Compact -> CompactContent(
                            m.content, compactOf(m.content, m.activity),
                            with(density) { pad.toDp() }, with(density) { (leadW + gap).toDp() },
                            m.key, input,
                        )
                        is Mode.Expanded -> ExpandedContent(m.content, m.key, with(density) { h.toDp() }, input)
                    }
                }
            }
        }

        if (IslandFitPreview.active.value && geo.hasCutout) {
            Box(
                Modifier
                    .offset { IntOffset(geo.centerX - geo.idleWidth / 2, geo.centerY - geo.idleHeight / 2) }
                    .size(with(density) { geo.idleWidth.toDp() }, with(density) { geo.idleHeight.toDp() })
                    .border(2.dp, scheme.primary, RoundedCornerShape(50)),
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
                val image = c?.image
                if (image != null) {
                    Picture(image, Modifier.size(with(density) { (h * 0.7f).toDp() }), CircleShape)
                } else {
                    c?.icon?.let { Icon(it, null, tint = c.readableAccent(scheme.primary), modifier = Modifier.size(18.dp)) }
                }
            }
        }
    }
}

private fun IslandContent.accentColor(fallback: Color): Color = accent?.let { Color(it) } ?: fallback

/** The accent, unless it is too dark to read on black (album art can be). */
private fun IslandContent.readableAccent(fallback: Color): Color =
    accent?.let { Color(it) }?.takeIf { it.luminance() > 0.12f } ?: fallback

/** The expanded card's colour: from the album art, green for charging, the app's colour, else the theme. */
private fun cardColor(c: IslandContent, fallback: Color): Color = when (val l = c.live) {
    is LiveDetail.Media -> l.tint?.let { Color(cardTint(it)) } ?: fallback
    is LiveDetail.Charging -> Color(cardTint(GREEN))
    else -> c.accent?.let { Color(cardTint(it.toInt())) } ?: fallback
}

private fun IslandContent.pictureShape(): Shape = if (live is LiveDetail.Media) RoundedCornerShape(25) else CircleShape

@Composable
private fun Picture(image: ImageBitmap, modifier: Modifier, shape: Shape) {
    Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier.clip(shape))
}

@Composable
private fun IconWithRing(c: IslandContent, box: Dp, icon: Dp) {
    val tint = when {
        c.live is LiveDetail.Clock && c.live.kind == LiveKind.RECORDER -> Color(0xFFFF8A80)
        c.live is LiveDetail.Call -> Color(GREEN)
        else -> c.readableAccent(MaterialTheme.colorScheme.primary)
    }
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
private fun Leading(c: IslandContent, size: Dp) {
    val image = c.image
    if (image != null && c.progress == null) {
        Picture(image, Modifier.size(size), c.pictureShape())
    } else {
        IconWithRing(c, size, if (c.progress != null) size * 0.58f else size * 0.75f)
    }
}

/** Seconds that tick only while this is on screen. */
@Composable
private fun rememberWallClock(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1000 - value % 1000)
        }
    }
    return now
}

@Composable
private fun TickingText(base: Long, countDown: Boolean, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    val now = rememberWallClock()
    Text(clockText(base, countDown, now), style = style.merge(Tabular), color = color, maxLines = 1, modifier = modifier)
}

/**
 * Little level bars that dance while music plays and rest when it pauses. Paused, nothing
 * animates at all, so a paused song costs no frames.
 */
@Composable
private fun Bars(playing: Boolean, color: Color, modifier: Modifier = Modifier) {
    if (playing) DancingBars(color, modifier) else DrawBars(List(4) { 0.2f }, color, modifier)
}

/** Steps about 12 times a second rather than every frame: it reads the same, for far fewer frames. */
@Composable
private fun DancingBars(color: Color, modifier: Modifier) {
    val levels by produceState(barLevels(0)) {
        val start = SystemClock.uptimeMillis()
        while (true) {
            value = barLevels(SystemClock.uptimeMillis() - start)
            delay(BAR_STEP_MS)
        }
    }
    DrawBars(levels, color, modifier)
}

private const val BAR_STEP_MS = 83L

@Composable
private fun DrawBars(levels: List<Float>, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val n = levels.size
        val w = size.width / (n * 2 - 1)
        levels.forEachIndexed { i, level ->
            val bh = size.height * level
            drawRoundRect(
                color,
                topLeft = androidx.compose.ui.geometry.Offset(i * 2 * w, (size.height - bh) / 2),
                size = androidx.compose.ui.geometry.Size(w, bh),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2),
            )
        }
    }
}

@Composable
private fun CompactContent(c: IslandContent, spec: Compact, pad: Dp, trailingStart: Dp, key: String, input: IslandInput) {
    val style = MaterialTheme.typography.labelLarge
    val scheme = MaterialTheme.colorScheme
    val accent = c.readableAccent(scheme.primary)
    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier.align(Alignment.CenterStart).padding(start = pad),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Leading(c, ICON_BOX)
            spec.title?.let {
                Spacer(Modifier.width(INNER_GAP))
                Text(it, style = style, color = scheme.onSurface, maxLines = 1)
            }
        }
        // Hugs the right edge, like the icon hugs the left.
        val end = Modifier.align(Alignment.CenterEnd).padding(start = trailingStart + INNER_GAP, end = pad)
        when (val t = spec.trailing) {
            is Trailing.Words -> Text(
                t.text,
                style = style,
                color = if (t.accent) accent else scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = end,
            )
            is Trailing.Ticking -> TickingText(t.base, t.countDown, style, accent, end)
            is Trailing.Bars -> Bars(t.playing, accent, end.size(BARS_WIDTH, 14.dp))
            is Trailing.Level -> LevelBar(t, "$key:level", accent, input, end.size(LEVEL_WIDTH, 24.dp))
        }
    }
}

/** A thick rounded level, filled from the left; dragging it moves the level as the finger goes. */
@Composable
private fun LevelBar(t: Trailing.Level, id: String, color: Color, input: IslandInput, modifier: Modifier) {
    val set by rememberUpdatedState(t.set)
    DisposableEffect(id) { onDispose { input.targets.remove(id) } }
    val dragging = input.seeking?.takeIf { it.first == id }?.second
    val shown by animateFloatAsState(dragging ?: t.fraction, spring(stiffness = 1500f), label = "level")
    val track = Color.White.copy(alpha = 0.22f)
    Canvas(
        modifier.onGloballyPositioned { coords ->
            input.targets.set(HitTargets.Seek(id, coords.box(), live = true) { f -> set(f) })
        },
    ) {
        val bh = 8.dp.toPx()
        val top = (size.height - bh) / 2
        val r = androidx.compose.ui.geometry.CornerRadius(bh / 2)
        drawRoundRect(track, topLeft = Offset(0f, top), size = androidx.compose.ui.geometry.Size(size.width, bh), cornerRadius = r)
        val w = (size.width * shown).coerceAtLeast(if (shown > 0f) bh else 0f)
        if (w > 0f) drawRoundRect(color, topLeft = Offset(0f, top), size = androidx.compose.ui.geometry.Size(w, bh), cornerRadius = r)
    }
}

@Composable
private fun ExpandedContent(c: IslandContent, key: String, band: Dp, input: IslandInput) {
    Column(Modifier.fillMaxSize().padding(top = band)) {
        when (val l = c.live) {
            is LiveDetail.Media -> MediaCard(c, l, key, input)
            is LiveDetail.Charging -> ChargingCard(l)
            else -> GeneralCard(c, l, key, input)
        }
    }
}

// ---- cards ----------------------------------------------------------------------------

/** The user's app widget under the band; touches on it are passed to its view. */
@Composable
private fun WidgetCard(input: IslandInput, band: Dp) {
    val v = input.widget ?: return
    val id = "widget"
    DisposableEffect(id) { onDispose { input.targets.remove(id) } }
    val density = LocalDensity.current
    Box(
        Modifier
            .fillMaxSize()
            .padding(top = band, start = 12.dp, end = 12.dp, bottom = 12.dp)
            .clip(RoundedCornerShape(20.dp))
            .onGloballyPositioned { coords ->
                input.targets.set(HitTargets.Forward(id, coords.box()) { e -> forwardTouch(v, e) })
                val wDp = with(density) { coords.size.width.toDp().value }
                val hDp = with(density) { coords.size.height.toDp().value }
                (v as? AppWidgetHostView)?.let { host ->
                    runCatching { host.updateAppWidgetSize(Bundle(), listOf(SizeF(wDp, hDp))) }
                }
            },
    ) {
        AndroidView(
            factory = { (v.parent as? ViewGroup)?.removeView(v); v },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** Replays a touch from the island's touch window on [v], in its own coordinates. */
private fun forwardTouch(v: View, event: MotionEvent) {
    val at = IntArray(2)
    v.getLocationOnScreen(at)
    val local = MotionEvent.obtain(event)
    local.setLocation(event.rawX - at[0], event.rawY - at[1])
    v.dispatchTouchEvent(local)
    local.recycle()
}

@Composable
private fun ColumnScope.GeneralCard(c: IslandContent, l: LiveDetail?, key: String, input: IslandInput) {
    val scheme = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val image = (l as? LiveDetail.Navigation)?.image ?: c.image
        if (image != null) Picture(image, Modifier.size(48.dp), c.pictureShape()) else IconWithRing(c, 48.dp, 26.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            c.app?.let { Text(it, style = type.labelMedium, color = scheme.onSurfaceVariant, maxLines = 1) }
            Text(c.text, style = type.titleMedium, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            c.detail?.let {
                Text(it, style = type.bodyMedium, color = scheme.onSurfaceVariant, maxLines = if (l == null) 3 else 2, overflow = TextOverflow.Ellipsis)
            }
        }
        val base = when (l) {
            is LiveDetail.Clock -> l.base?.let { it to l.countDown }
            is LiveDetail.Call -> l.base?.let { it to false }
            else -> null
        }
        if (base != null) {
            Spacer(Modifier.width(12.dp))
            TickingText(base.first, base.second, type.headlineSmall, c.readableAccent(scheme.primary))
        }
    }
    if (l is LiveDetail.Progress && l.fraction != null) {
        Spacer(Modifier.height(10.dp))
        LinearWavyProgressIndicator(
            progress = { l.fraction },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            color = c.readableAccent(scheme.primary),
            trackColor = scheme.surfaceContainerHighest,
        )
    }
    if (c.actions.isNotEmpty()) {
        Spacer(Modifier.weight(1f))
        ActionRow(c, l, key, input)
        Spacer(Modifier.height(14.dp))
    }
}

/** The notification's buttons as pills; a call gets round red and green ones instead. */
@Composable
private fun ActionRow(c: IslandContent, l: LiveDetail?, key: String, input: IslandInput) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, if (l is LiveDetail.Call) Alignment.CenterHorizontally else Alignment.End),
    ) {
        c.actions.forEachIndexed { i, a ->
            val id = "$key:action:$i"
            if (l is LiveDetail.Call && a.icon != null) {
                val hangUp = i == 0
                CardButton(
                    id, a, input, Modifier.size(width = 72.dp, height = 44.dp),
                    container = if (hangUp) Color(0xFFE5484D) else Color(GREEN),
                    content = if (hangUp) Color.White else Color(0xFF00210E),
                    iconOnly = true,
                )
            } else {
                CardButton(
                    id, a, input, Modifier.height(40.dp),
                    container = scheme.surfaceContainerHighest.copy(alpha = 0.9f),
                    content = scheme.onSurface,
                    iconOnly = false,
                )
            }
        }
    }
}

@Composable
private fun MediaCard(c: IslandContent, m: LiveDetail.Media, key: String, input: IslandInput) {
    val scheme = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val accent = c.readableAccent(scheme.primary).let { if (m.tint != null) lerpToWhite(it) else it }
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val art = m.art
        if (art != null) Picture(art, Modifier.size(56.dp), RoundedCornerShape(14.dp)) else IconWithRing(c, 56.dp, 28.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(m.title, style = type.titleMedium, color = Color.White, maxLines = 1, modifier = Modifier.basicMarquee())
            m.artist?.let { Text(it, style = type.bodyMedium, color = Color.White.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        Bars(m.playing, accent, Modifier.size(BARS_WIDTH, 16.dp))
    }

    // Position: worked out from the last playback state, ticking only while this card is shown.
    val now by produceState(SystemClock.elapsedRealtime(), m.playing) {
        while (true) {
            value = SystemClock.elapsedRealtime()
            if (!m.playing) break
            delay(250)
        }
    }
    val seekId = "$key:seek"
    val dragging = input.seeking?.takeIf { it.first == seekId }?.second
    val position = mediaPosition(m.position, m.speed, m.updatedAt, now, m.duration, m.playing)
    val shown = dragging?.let { (it * m.duration).toLong() } ?: position
    val fraction = if (m.duration > 0) (shown.toFloat() / m.duration).coerceIn(0f, 1f) else 0f
    val wave by animateFloatAsState(if (m.playing && dragging == null) 1f else 0f, spring(stiffness = 200f), label = "wave")
    val seek = m.seek
    val seekUpdated by rememberUpdatedState(seek)
    if (seek != null) DisposableEffect(seekId) { onDispose { input.targets.remove(seekId) } }

    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(formatClock(shown), style = type.labelSmall.merge(Tabular), color = Color.White.copy(alpha = 0.75f))
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier
                .weight(1f)
                .height(24.dp)
                .onGloballyPositioned { coords ->
                    if (seek != null) {
                        input.targets.set(HitTargets.Seek(seekId, coords.box()) { f -> seekUpdated?.invoke((f * m.duration).toLong()) })
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            LinearWavyProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth(),
                color = accent,
                trackColor = Color.White.copy(alpha = 0.22f),
                amplitude = { wave },
                // A still wave when paused: no frames are drawn for it.
                waveSpeed = if (m.playing) WavyProgressIndicatorDefaults.LinearDeterminateWavelength else 0.dp,
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(if (m.duration > 0) formatClock(m.duration) else "", style = type.labelSmall.merge(Tabular), color = Color.White.copy(alpha = 0.75f))
    }

    Spacer(Modifier.height(10.dp))
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        c.actions.forEachIndexed { i, a ->
            // Play/pause is the big one, filled with the album's colour.
            val big = a.icon == Icons.Rounded.Pause || a.icon == Icons.Rounded.PlayArrow
            CardButton(
                "$key:media:$i", a, input,
                Modifier.size(width = if (big) 72.dp else 48.dp, height = 48.dp),
                container = if (big) accent else Color.White.copy(alpha = 0.12f),
                content = if (big) Color(cardTint(m.tint ?: 0xFF202020.toInt())) else Color.White,
                iconOnly = true,
            )
        }
    }
}

/** A softer, lighter version of a colour, for controls on a tinted card. */
private fun lerpToWhite(c: Color): Color = Color(
    red = c.red + (1 - c.red) * 0.45f,
    green = c.green + (1 - c.green) * 0.45f,
    blue = c.blue + (1 - c.blue) * 0.45f,
)

@Composable
private fun ChargingCard(start: LiveDetail.Charging) {
    val context = LocalContext.current
    val type = MaterialTheme.typography
    // Live numbers, read every 2 s only while this card is on screen.
    val live by produceState(start) {
        while (true) {
            value = readCharging(context, start)
            delay(2000)
        }
    }
    val green = Color(GREEN)
    val locale = LocalConfiguration.current.locales[0]
    Box(Modifier.fillMaxSize()) {
        Wave(live.level / 100f, green.copy(alpha = 0.22f), Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, top = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bolt, contentDescription = null, tint = green, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(6.dp))
                Text("${live.level}%", style = type.displaySmall, color = Color.White)
                Spacer(Modifier.weight(1f))
                live.fullIn?.let { Text(it, style = type.bodyMedium, color = Color.White.copy(alpha = 0.8f), maxLines = 2) }
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Stat(live.watts?.let { String.format(locale, "%.1f W", it) })
                Stat(live.volts?.let { String.format(locale, "%.2f V", it) })
                Stat(live.celsius?.let { String.format(locale, "%.1f °C", it) })
            }
        }
    }
}

@Composable
private fun Stat(text: String?) {
    Text(text ?: "–", style = MaterialTheme.typography.titleMedium.merge(Tabular), color = Color.White)
}

private fun readCharging(context: Context, previous: LiveDetail.Charging): LiveDetail.Charging = runCatching {
    val sticky: Intent? = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val level = sticky?.let {
        val l = it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val s = it.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (l >= 0 && s > 0) l * 100 / s else null
    } ?: previous.level
    val mv = sticky?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)?.takeIf { it > 0 }
    val tenths = sticky?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeIf { it != Int.MIN_VALUE }
    val current = context.getSystemService(BatteryManager::class.java)
        .getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        .takeIf { it != Int.MIN_VALUE }
    previous.copy(
        level = level,
        watts = if (current != null && mv != null) chargingWatts(current, mv) else previous.watts,
        volts = mv?.let { it / 1000.0 } ?: previous.volts,
        celsius = tenths?.let { it / 10.0 } ?: previous.celsius,
    )
}.getOrDefault(previous)

/** A gently moving water line at [level] (0..1). */
@Composable
private fun Wave(level: Float, color: Color, modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "wave")
    val phase by t.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(2600)), label = "phase")
    val shown by animateFloatAsState(level.coerceIn(0f, 1f), spring(stiffness = 120f), label = "level")
    Canvas(modifier) {
        val y0 = size.height * (1 - shown)
        val amp = 6.dp.toPx()
        val path = Path().apply {
            moveTo(0f, size.height)
            var x = 0f
            while (x <= size.width) {
                lineTo(x, y0 + amp * sin(phase + x / size.width * 2 * PI.toFloat() * 1.5f))
                x += 4f
            }
            lineTo(size.width, size.height)
            close()
        }
        drawPath(path, color)
    }
}

// ---- buttons --------------------------------------------------------------------------

private fun LayoutCoordinates.box(): Box {
    val r = boundsInWindow()
    return Box(r.left.roundToInt(), r.top.roundToInt(), r.right.roundToInt(), r.bottom.roundToInt())
}

/**
 * A button on a card. The card's window never takes touches; the island's touch window finds
 * this button through [input] and draws it pressed (it squeezes into a squircle, the Expressive
 * way).
 */
@Composable
private fun CardButton(
    id: String,
    action: IslandAction,
    input: IslandInput,
    modifier: Modifier,
    container: Color,
    content: Color,
    iconOnly: Boolean,
) {
    val current by rememberUpdatedState(action)
    val pressed = input.pressed == id
    val scale by animateFloatAsState(if (pressed) 0.9f else 1f, spring(dampingRatio = 0.5f, stiffness = 900f), label = "scale")
    val corner by animateDpAsState(if (pressed) 14.dp else 28.dp, spring(stiffness = 900f), label = "corner")
    DisposableEffect(id) { onDispose { input.targets.remove(id) } }
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(corner))
            .background(container)
            .onGloballyPositioned { input.targets.set(HitTargets.Button(id, it.box()) { current.run() }) }
            .padding(horizontal = if (iconOnly) 0.dp else 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        val icon: ImageVector? = action.icon
        if (icon != null && iconOnly) {
            Icon(icon, contentDescription = action.label, tint = content, modifier = Modifier.size(24.dp))
        } else {
            Text(action.label, style = MaterialTheme.typography.labelLarge, color = content, maxLines = 1)
        }
    }
}
