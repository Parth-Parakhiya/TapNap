package com.gestura.app.island

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A rectangle in screen pixels (android.graphics.Rect isn't usable in plain unit tests). */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
}

/** How big the island is once something shows: pill height, side-slot width, widest it may get. */
enum class IslandSize(val heightDp: Int, val slotDp: Int, val maxWidthDp: Int) {
    SMALL(30, 40, 300),
    MEDIUM(34, 48, 340),
    LARGE(38, 56, 380),
}

/** The user's nudges so the idle pill sits exactly over their camera: move right/down, grow. */
data class Fit(val dxDp: Int, val dyDp: Int, val growDp: Int)

/**
 * Where the island lives, in screen pixels. [idleWidth] x [idleHeight] is the black shape that
 * covers the camera when nothing is showing (0 wide without a cutout: nothing is drawn idle).
 */
data class IslandGeometry(
    val visible: Boolean,
    val centerX: Int,
    val centerY: Int,
    val idleWidth: Int,
    val idleHeight: Int,
    val compactHeight: Int,
    val slot: Int,
    val maxWidth: Int,
    val hasCutout: Boolean,
)

/** Kept clear of each screen edge when the island is at its widest. */
private const val EDGE_MARGIN_DP = 16

/** A camera further than this share of the screen width from the middle isn't one to wrap. */
private const val OFF_CENTRE = 0.1f

/**
 * Fits the island to the top camera cutout. Only portrait shows it: in landscape the camera is
 * at a side, and an island floating over content there would look wrong. A camera in a corner
 * (some phones, many foldables' inner screens) gets a centred pill at the camera's height that
 * floats with nothing drawn while idle.
 */
fun islandGeometry(
    cutoutTop: Box?,
    rotationIsPortrait: Boolean,
    screenWidth: Int,
    statusBarHeight: Int,
    density: Float,
    size: IslandSize,
    fit: Fit,
): IslandGeometry {
    fun px(dp: Int) = (dp * density).roundToInt()
    val grow = px(fit.growDp)
    val centred = cutoutTop?.takeIf { abs((it.left + it.right) / 2 - screenWidth / 2) <= screenWidth * OFF_CENTRE }
    val centerX = (centred?.let { (it.left + it.right) / 2 } ?: (screenWidth / 2)) + px(fit.dxDp)
    val centerY = (cutoutTop?.let { (it.top + it.bottom) / 2 } ?: (statusBarHeight / 2)) + px(fit.dyDp)
    val idleWidth = centred?.let { it.width + grow } ?: 0
    val idleHeight = centred?.let { it.height + grow } ?: 0
    return IslandGeometry(
        visible = rotationIsPortrait,
        centerX = centerX,
        centerY = centerY,
        idleWidth = idleWidth,
        idleHeight = idleHeight,
        compactHeight = max(px(size.heightDp), idleHeight),
        slot = px(size.slotDp),
        maxWidth = min(px(size.maxWidthDp), screenWidth - 2 * px(EDGE_MARGIN_DP)),
        hasCutout = centred != null,
    )
}
