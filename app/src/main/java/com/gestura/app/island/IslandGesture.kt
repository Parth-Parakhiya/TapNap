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

/** What a gesture on the island does, given what it shows. */
enum class IslandMove { EXPAND, COLLAPSE, OPEN_MAIN, OPEN_ALERT, DISMISS, CLEAR, NONE }

/**
 * Like the shade's own surfaces: a tap opens the card, a tap on the card opens the app, a hold
 * opens the app straight away, a swipe down opens the card and a swipe up puts it away. A plain
 * alert (no card) goes away on tap; swiping a peek sideways clears its notification too.
 */
fun islandMove(g: IslandGesture, v: IslandState.View): IslandMove {
    val peek = v.alert?.expandable == true
    return when (g) {
        IslandGesture.TAP -> when {
            v.widgetOpen -> IslandMove.COLLAPSE // the widget takes taps on its own body
            v.expanded && v.alert != null -> IslandMove.OPEN_ALERT
            v.expanded -> IslandMove.OPEN_MAIN
            peek -> IslandMove.EXPAND
            v.alert != null -> IslandMove.DISMISS
            v.main != null -> IslandMove.EXPAND
            v.widget -> IslandMove.EXPAND
            else -> IslandMove.NONE
        }
        IslandGesture.LONG_PRESS -> when {
            v.expanded -> IslandMove.NONE
            peek -> IslandMove.OPEN_ALERT
            v.alert != null -> IslandMove.DISMISS
            v.main != null -> IslandMove.OPEN_MAIN
            else -> IslandMove.NONE
        }
        IslandGesture.SWIPE_DOWN -> IslandMove.EXPAND
        IslandGesture.SWIPE_UP -> if (v.expanded) IslandMove.COLLAPSE else IslandMove.DISMISS
        IslandGesture.SWIPE_LEFT, IslandGesture.SWIPE_RIGHT -> IslandMove.CLEAR
        IslandGesture.NONE -> IslandMove.NONE
    }
}
