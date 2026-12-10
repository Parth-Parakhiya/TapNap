package com.gestura.app

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPainter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/**
 * A short looping picture of how to do a gesture, ending with what it does
 * (the icon of the action it's set to). Drawn, not a video, so it follows the
 * wallpaper colours and dark theme. Holds still when animations are off.
 */
@Composable
fun GestureIllustration(feature: Feature, result: ImageVector?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val still = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val period = when (feature) {
        Feature.FLIP, Feature.PUT_AWAY, Feature.POCKET, Feature.VOLUME -> 3200
        else -> 2600
    }
    val t = if (still) {
        0.8f
    } else {
        val loop = rememberInfiniteTransition(label = "illustration")
        val v by loop.animateFloat(
            0f, 1f,
            infiniteRepeatable(tween(period, easing = LinearEasing), RepeatMode.Restart),
            label = "t",
        )
        v
    }
    val scheme = MaterialTheme.colorScheme
    val colors = Palette(
        body = scheme.onSurfaceVariant,
        screen = scheme.surfaceContainerHighest,
        accent = scheme.primary,
        accentSoft = scheme.primaryContainer,
        onAccent = scheme.onPrimary,
        finger = scheme.tertiary,
    )
    val resultPainter = result?.let { rememberVectorPainter(it) }
    Canvas(
        modifier
            .fillMaxWidth()
            .height(180.dp)
            .clearAndSetSemantics { },
    ) {
        val s = Scene(this, t, colors, resultPainter)
        when (feature) {
            Feature.DOUBLE_TAP -> s.doubleTap()
            Feature.CHOP -> s.chop()
            Feature.TWIST -> s.twist()
            Feature.BACK_TAP -> s.backTap()
            Feature.SHAKE -> s.shake()
            Feature.FLIP -> s.flip()
            Feature.PUT_AWAY, Feature.POCKET -> s.pocket()
            Feature.WAVE -> s.wave()
            Feature.VOLUME -> s.volume()
            Feature.EDGE -> s.edge()
            Feature.BUBBLE -> s.bubble()
            Feature.PANEL -> s.panel()
            Feature.BRIGHTNESS -> s.brightness()
            Feature.ISLAND -> s.island()
        }
    }
}

private data class Palette(
    val body: Color,
    val screen: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val finger: Color,
)

/** Progress through [a]..[b] of the loop, 0 before and 1 after. */
private fun seg(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)

/** Ease out, then in again: 0 → 1 → 0 over the segment. */
private fun bump(p: Float) = sin(p * PI).toFloat()

private fun easeOut(p: Float) = 1 - (1 - p) * (1 - p)

private class Scene(
    val d: DrawScope,
    val t: Float,
    val c: Palette,
    val result: VectorPainter?,
) {
    val dp = d.density
    val cx = d.size.width / 2
    val cy = d.size.height / 2
    val phoneW = 64 * dp
    val phoneH = 128 * dp

    // ---- building blocks -----------------------------------------------------------

    fun phone(
        center: Offset = Offset(cx, cy),
        screen: Color = c.screen,
        back: Boolean = false,
        alpha: Float = 1f,
    ) = with(d) {
        val tl = Offset(center.x - phoneW / 2, center.y - phoneH / 2)
        val r = CornerRadius(14 * dp)
        drawRoundRect(if (back) c.body.copy(alpha = 0.18f * alpha) else screen.copy(alpha = alpha), tl, Size(phoneW, phoneH), r)
        drawRoundRect(c.body.copy(alpha = alpha), tl, Size(phoneW, phoneH), r, style = Stroke(2.5f * dp))
        if (back) {
            // Camera bar across the top of the back, like a Pixel.
            drawRoundRect(
                c.body.copy(alpha = 0.55f * alpha),
                Offset(tl.x + 8 * dp, tl.y + 16 * dp), Size(phoneW - 16 * dp, 12 * dp), CornerRadius(6 * dp),
            )
        } else {
            // Front camera dot.
            drawCircle(c.body.copy(alpha = 0.6f * alpha), 2.5f * dp, Offset(center.x, tl.y + 8 * dp))
        }
    }

    fun finger(at: Offset, alpha: Float = 1f, pressed: Boolean = false) = with(d) {
        drawCircle(c.finger.copy(alpha = 0.25f * alpha), (if (pressed) 15f else 13f) * dp, at)
        drawCircle(c.finger.copy(alpha = 0.85f * alpha), (if (pressed) 8f else 7f) * dp, at)
    }

    fun ripple(at: Offset, p: Float) = with(d) {
        if (p <= 0f || p >= 1f) return@with
        drawCircle(c.accent.copy(alpha = 0.6f * (1 - p)), (8 + 22 * p) * dp, at, style = Stroke(2 * dp))
    }

    /** Motion lines trailing behind something moving the other way. */
    fun streaks(from: Offset, dx: Float, dy: Float, strength: Float) = with(d) {
        if (strength <= 0.05f) return@with
        for (i in -1..1) {
            val o = Offset(from.x + i * 14 * dp * (if (dx == 0f) 1f else 0f), from.y + i * 14 * dp * (if (dy == 0f) 1f else 0f))
            drawLine(
                c.accent.copy(alpha = 0.5f * strength),
                o, Offset(o.x + dx * strength, o.y + dy * strength),
                strokeWidth = 3 * dp, cap = StrokeCap.Round,
            )
        }
    }

    /** The action's icon popping in at the end of the loop. */
    fun outcome(start: Float = 0.72f, at: Offset = Offset(cx + phoneW / 2 + 44 * dp, cy)) = with(d) {
        val p = seg(t, start, start + 0.1f)
        val fade = 1 - seg(t, 0.95f, 1f)
        if (p <= 0f) return@with
        val k = easeOut(p) * (1 + 0.12f * bump(p))
        val r = 24 * dp * k
        drawCircle(c.accent.copy(alpha = fade), r, at)
        val painter = result ?: return@with
        val icon = 26 * dp * k
        translate(at.x - icon / 2, at.y - icon / 2) {
            with(painter) { draw(Size(icon, icon), alpha = fade, colorFilter = ColorFilter.tint(c.onAccent)) }
        }
    }

    // ---- gestures --------------------------------------------------------------------

    fun doubleTap() {
        val at = Offset(cx, cy + 10 * dp)
        val tap1 = seg(t, 0.15f, 0.25f)
        val tap2 = seg(t, 0.32f, 0.42f)
        val dim = seg(t, 0.5f, 0.62f)
        phone(screen = lerp(c.screen, Color.Black, dim * 0.85f))
        ripple(at, seg(t, 0.18f, 0.4f))
        ripple(at, seg(t, 0.35f, 0.57f))
        val present = seg(t, 0.05f, 0.12f) * (1 - seg(t, 0.5f, 0.58f))
        finger(at, present, pressed = bump(tap1) > 0.3f || bump(tap2) > 0.3f)
        outcome()
    }

    fun chop() {
        // Two sharp drops and recoveries.
        val y = 30 * dp * (bump(seg(t, 0.1f, 0.26f)) + bump(seg(t, 0.32f, 0.48f)))
        val speed = bump(seg(t, 0.1f, 0.26f)) + bump(seg(t, 0.32f, 0.48f))
        val center = Offset(cx, cy - 12 * dp + y)
        streaks(Offset(cx - phoneW / 2 - 18 * dp, center.y - 30 * dp), 0f, -26 * dp, speed)
        phone(center)
        outcome()
    }

    fun twist() {
        // Turning about the long axis looks like the phone getting narrower and wider.
        val turn = sin(seg(t, 0.08f, 0.55f) * 4 * PI).toFloat()
        val squeeze = 1 - 0.75f * kotlin.math.abs(turn)
        d.scale(scaleX = squeeze.coerceAtLeast(0.25f), scaleY = 1f, pivot = Offset(cx, cy)) {
            phone(back = turn < 0 && kotlin.math.abs(turn) > 0.6f)
        }
        d.drawArc(
            c.accent.copy(alpha = 0.5f * (1 - seg(t, 0.55f, 0.65f))),
            startAngle = 200f, sweepAngle = 140f, useCenter = false,
            topLeft = Offset(cx - 52 * dp, cy + phoneH / 2 - 6 * dp), size = Size(104 * dp, 24 * dp),
            style = Stroke(3 * dp, cap = StrokeCap.Round),
        )
        outcome()
    }

    fun backTap() {
        phone(back = true)
        val at = Offset(cx, cy - 8 * dp)
        val present = seg(t, 0.05f, 0.12f) * (1 - seg(t, 0.5f, 0.58f))
        ripple(at, seg(t, 0.18f, 0.4f))
        ripple(at, seg(t, 0.35f, 0.57f))
        finger(at, present, pressed = bump(seg(t, 0.15f, 0.25f)) > 0.3f || bump(seg(t, 0.32f, 0.42f)) > 0.3f)
        outcome()
    }

    fun shake() {
        val p = seg(t, 0.08f, 0.56f)
        val x = 22 * dp * sin(p * 6 * PI).toFloat() * bump(p)
        streaks(Offset(cx - x * 2.2f, cy - phoneH / 2 - 14 * dp), -x * 0.8f, 0f, bump(p))
        phone(Offset(cx + x, cy))
        outcome()
    }

    fun flip() {
        // Turn over (squash through edge-on) and settle face down; a moment later, quiet.
        val p = seg(t, 0.1f, 0.4f)
        val k = kotlin.math.cos(p * PI).toFloat()
        val lie = easeOut(seg(t, 0.1f, 0.4f))
        d.rotate(90f * lie, Offset(cx, cy)) {
            d.scale(scaleX = 1f, scaleY = kotlin.math.abs(k).coerceAtLeast(0.08f), pivot = Offset(cx, cy)) {
                phone(back = k < 0)
            }
        }
        // Table line.
        d.drawLine(
            c.body.copy(alpha = 0.35f), Offset(cx - 90 * dp, cy + phoneW / 2 + 6 * dp),
            Offset(cx + 90 * dp, cy + phoneW / 2 + 6 * dp), strokeWidth = 2 * dp, cap = StrokeCap.Round,
        )
        outcome(start = 0.6f, at = Offset(cx, cy - phoneW / 2 - 36 * dp))
    }

    fun pocket() {
        // Slide down into a pocket, then what that does (lock, or pocket protection's shield).
        val drop = easeOut(seg(t, 0.1f, 0.45f))
        val pocketTop = cy + 6 * dp
        val center = Offset(cx, cy - 34 * dp + drop * 70 * dp)
        d.clipRectAbove(pocketTop + 70 * dp) { phone(center) }
        with(d) {
            val path = Path().apply {
                moveTo(cx - 58 * dp, pocketTop)
                lineTo(cx - 52 * dp, size.height - 6 * dp)
                quadraticTo(cx, size.height + 6 * dp, cx + 52 * dp, size.height - 6 * dp)
                lineTo(cx + 58 * dp, pocketTop)
                close()
            }
            drawPath(path, c.accentSoft)
            drawPath(path, c.body.copy(alpha = 0.5f), style = Stroke(2 * dp))
            drawLine(c.body.copy(alpha = 0.4f), Offset(cx - 50 * dp, pocketTop + 10 * dp), Offset(cx + 50 * dp, pocketTop + 10 * dp), 1.5f * dp)
        }
        outcome(start = 0.58f, at = Offset(cx + 100 * dp, cy - 30 * dp))
    }

    fun wave() {
        phone()
        // A hand passing over the top of the screen, near the front camera.
        val p = seg(t, 0.1f, 0.55f)
        val x = cx - 110 * dp + 220 * dp * p
        val y = cy - phoneH / 2 + 18 * dp
        val alpha = bump(p)
        with(d) {
            drawRoundRect(
                c.finger.copy(alpha = 0.35f * alpha),
                Offset(x - 22 * dp, y - 16 * dp), Size(44 * dp, 32 * dp), CornerRadius(16 * dp),
            )
            for (i in 0..3) {
                drawLine(
                    c.finger.copy(alpha = 0.55f * alpha),
                    Offset(x - 15 * dp + i * 10 * dp, y - 16 * dp), Offset(x - 15 * dp + i * 10 * dp, y - 32 * dp),
                    strokeWidth = 6 * dp, cap = StrokeCap.Round,
                )
            }
        }
        outcome()
    }

    fun volume() {
        phone()
        // Side button on the right; held down while a ring fills.
        val press = seg(t, 0.1f, 0.15f) * (1 - seg(t, 0.62f, 0.67f))
        val hold = seg(t, 0.15f, 0.55f)
        val bx = cx + phoneW / 2
        val by = cy - 22 * dp
        with(d) {
            drawRoundRect(
                c.accent,
                Offset(bx - press * 2 * dp, by - 16 * dp), Size(5 * dp, 32 * dp), CornerRadius(3 * dp),
            )
            if (press > 0f) {
                drawArc(
                    c.accent, -90f, 360f * hold, false,
                    topLeft = Offset(bx + 12 * dp, by - 14 * dp), size = Size(28 * dp, 28 * dp),
                    style = Stroke(3 * dp, cap = StrokeCap.Round),
                )
            }
        }
        finger(Offset(bx + 26 * dp, by), seg(t, 0.03f, 0.1f) * (1 - seg(t, 0.62f, 0.7f)), pressed = press > 0.5f)
        outcome(at = Offset(cx - phoneW / 2 - 50 * dp, cy))
    }

    fun edge() {
        phone()
        val right = cx + phoneW / 2
        val handleY = cy - 10 * dp
        val p = seg(t, 0.12f, 0.45f)
        val pull = easeOut(p)
        with(d) {
            drawRoundRect(
                c.accent.copy(alpha = 0.5f + 0.5f * bump(p)),
                Offset(right - 6 * dp - pull * 3 * dp, handleY - 22 * dp), Size(3.5f * dp + pull * 2 * dp, 44 * dp), CornerRadius(3 * dp),
            )
            if (p > 0f && p < 1f) {
                drawLine(
                    c.accent.copy(alpha = 0.4f), Offset(right, handleY),
                    Offset(right - 40 * dp * pull, handleY), strokeWidth = 3 * dp, cap = StrokeCap.Round,
                )
            }
        }
        finger(Offset(right + 4 * dp - 40 * dp * pull, handleY), bump(seg(t, 0.06f, 0.52f)))
        outcome() // beside the edge it came from, like Android's back arrow
    }

    fun bubble() {
        phone()
        val at = Offset(cx + phoneW / 2 - 14 * dp, cy + 18 * dp)
        val tap = seg(t, 0.25f, 0.35f)
        with(d) {
            drawCircle(c.accent.copy(alpha = 0.85f), 9 * dp * (1 - 0.15f * bump(tap)), at)
            drawCircle(c.onAccent, 3.5f * dp, at)
        }
        ripple(at, seg(t, 0.28f, 0.5f))
        finger(Offset(at.x + 2 * dp, at.y + 2 * dp), bump(seg(t, 0.15f, 0.45f)), pressed = bump(tap) > 0.3f)
        outcome()
    }

    fun panel() {
        phone()
        val open = easeOut(seg(t, 0.15f, 0.4f)) * (1 - seg(t, 0.85f, 0.95f))
        if (open <= 0f) return
        with(d) {
            val w = phoneW - 12 * dp
            val h = 44 * dp
            val tl = Offset(cx - w / 2, cy - h / 2 + (1 - open) * 20 * dp)
            drawRoundRect(c.accentSoft.copy(alpha = open), tl, Size(w, h), CornerRadius(10 * dp))
            for (row in 0..1) for (col in 0..2) {
                drawCircle(
                    c.accent.copy(alpha = open),
                    5.5f * dp,
                    Offset(tl.x + w * (col + 0.5f) / 3, tl.y + h * (row + 0.5f) / 2),
                )
            }
        }
    }

    fun brightness() {
        val p = seg(t, 0.12f, 0.6f)
        val level = 0.15f + 0.85f * easeOut(p)
        phone(screen = lerp(c.screen.copy(alpha = 1f), c.accentSoft, level))
        val top = cy - phoneH / 2 + 10 * dp
        val x = cx - phoneW / 2 + 10 * dp + (phoneW - 20 * dp) * easeOut(p)
        with(d) {
            drawLine(c.body.copy(alpha = 0.3f), Offset(cx - phoneW / 2 + 10 * dp, top), Offset(cx + phoneW / 2 - 10 * dp, top), 3 * dp, cap = StrokeCap.Round)
            drawLine(c.accent, Offset(cx - phoneW / 2 + 10 * dp, top), Offset(x, top), 3 * dp, cap = StrokeCap.Round)
        }
        finger(Offset(x, top), bump(seg(t, 0.06f, 0.66f)))
        outcome()
    }

    /** The camera hole grows into a pill with an icon and a level, then shrinks back. */
    fun island() {
        phone()
        val grow = easeOut(seg(t, 0.1f, 0.35f)) * (1 - easeOut(seg(t, 0.75f, 0.95f)))
        val hole = 7 * dp
        val y = cy - phoneH / 2 + 12 * dp
        val w = hole + (phoneW - 22 * dp - hole) * grow
        val h = hole + 4 * dp * grow
        with(d) {
            drawRoundRect(Color.Black, Offset(cx - w / 2, y - h / 2), Size(w, h), CornerRadius(h / 2))
            val a = seg(t, 0.3f, 0.4f) * (1 - seg(t, 0.72f, 0.78f))
            if (a > 0f) {
                drawCircle(c.accent.copy(alpha = a), 2.6f * dp, Offset(cx - w / 2 + h / 2, y))
                drawLine(
                    c.accent.copy(alpha = a), Offset(cx + hole, y), Offset(cx + w / 2 - h / 2, y),
                    2.2f * dp, cap = StrokeCap.Round,
                )
            }
        }
    }
}

private fun lerp(a: Color, b: Color, f: Float) = Color(
    red = a.red + (b.red - a.red) * f,
    green = a.green + (b.green - a.green) * f,
    blue = a.blue + (b.blue - a.blue) * f,
    alpha = a.alpha + (b.alpha - a.alpha) * f,
)

/** Draw only what's above [y] (the phone disappearing into a pocket). */
private inline fun DrawScope.clipRectAbove(y: Float, block: DrawScope.() -> Unit) {
    drawContext.canvas.save()
    drawContext.canvas.clipRect(0f, 0f, size.width, y)
    block()
    drawContext.canvas.restore()
}
