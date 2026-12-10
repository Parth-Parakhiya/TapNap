package com.gestura.app.island

import kotlin.math.abs

enum class IslandGesture { TAP, LONG_PRESS, SWIPE_UP, SWIPE_DOWN, SWIPE_LEFT, SWIPE_RIGHT, NONE }

/**
 * Names a finished touch on the island. [dx]/[dy] run from the down point to the up point,
 * [maxTravel] is the farthest the finger got from the down point. A swipe has to cover three
 * touch slops along its main axis; a tap or long press must never leave the slop.
 */
fun classify(dx: Float, dy: Float, durationMs: Long, maxTravel: Float, slop: Float, longPressMs: Long): IslandGesture {
    val swipe = 3 * slop
    if (abs(dy) >= abs(dx) && abs(dy) > swipe) return if (dy < 0) IslandGesture.SWIPE_UP else IslandGesture.SWIPE_DOWN
    if (abs(dx) > abs(dy) && abs(dx) > swipe) return if (dx < 0) IslandGesture.SWIPE_LEFT else IslandGesture.SWIPE_RIGHT
    if (maxTravel <= slop) return if (durationMs < longPressMs) IslandGesture.TAP else IslandGesture.LONG_PRESS
    return IslandGesture.NONE
}
