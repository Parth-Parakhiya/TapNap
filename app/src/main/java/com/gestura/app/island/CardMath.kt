package com.gestura.app.island

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The tallest an expanded card's body (below the camera band) gets; the window is sized for it. */
const val MAX_CARD_BODY_DP = 184

private const val BUTTON_ROW_DP = 56

/** How tall [c]'s expanded card body is, in dp. */
fun cardBodyDp(c: IslandContent): Int {
    val buttons = if (c.actions.isNotEmpty() && c.live !is LiveDetail.Media) BUTTON_ROW_DP else 0
    val body = when (c.live) {
        is LiveDetail.Media -> 176
        is LiveDetail.Charging -> 120
        null -> if (c.detail != null) 96 else 80
        else -> 88
    }
    return min(MAX_CARD_BODY_DP, body + buttons)
}

/**
 * A dark container colour from a picture's colour, so white text always reads on it: same hue,
 * saturation capped, lightness set to 0.22.
 */
fun cardTint(argb: Int): Int {
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val hi = max(r, max(g, b))
    val lo = min(r, min(g, b))
    val l = (hi + lo) / 2
    val d = hi - lo
    val s = if (d == 0f) 0f else d / (1 - abs(2 * l - 1))
    val h = when {
        d == 0f -> 0f
        hi == r -> 60 * (((g - b) / d) % 6)
        hi == g -> 60 * ((b - r) / d + 2)
        else -> 60 * ((r - g) / d + 4)
    }.let { if (it < 0) it + 360 else it }
    return hsl(h, min(s, 0.6f), 0.22f)
}

private fun hsl(h: Float, s: Float, l: Float): Int {
    val c = (1 - abs(2 * l - 1)) * s
    val x = c * (1 - abs((h / 60) % 2 - 1))
    val m = l - c / 2
    val (r, g, b) = when ((h / 60).toInt()) {
        0 -> Triple(c, x, 0f)
        1 -> Triple(x, c, 0f)
        2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c)
        4 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    fun ch(v: Float) = ((v + m) * 255 + 0.5f).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
}

/** What a chronometer shows at [now]: time since [base], or left until it when counting down. */
fun clockMs(base: Long, countDown: Boolean, now: Long): Long =
    if (countDown) max(0, base - now) else max(0, now - base)

/** One music bar's height (0.25..1) at [tMs]: up for [halfMs], then down again. */
fun barLevel(tMs: Long, halfMs: Int): Float {
    val phase = (tMs % (2L * halfMs)).toFloat() / halfMs // 0..2
    val up = if (phase <= 1f) phase else 2f - phase
    return 0.25f + 0.75f * up
}

private val BAR_HALVES = intArrayOf(520, 380, 610, 450)

/** All four bars at [tMs]; each bounces at its own pace so they never line up. */
fun barLevels(tMs: Long): List<Float> = BAR_HALVES.map { barLevel(tMs, it) }
