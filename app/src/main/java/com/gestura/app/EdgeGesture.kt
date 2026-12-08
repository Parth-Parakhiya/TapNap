package com.gestura.app

import kotlin.math.abs
import kotlin.math.atan2

/** Classifies a finished touch on an edge handle. Pure, so it can be unit tested. */
object EdgeGesture {

    /** Angle from straight-in (degrees) beyond which a swipe counts as diagonal. */
    const val DIAGONAL_DEGREES = 28.0

    /**
     * @param inward distance moved away from the edge, into the screen (pixels)
     * @param dy vertical distance (positive = down)
     * @param slop touch slop
     * @param minSwipe distance a swipe must cover
     * @return a tap (the caller counts taps for [EdgeMove.DOUBLE_TAP]), a move, or nothing
     */
    fun classify(inward: Float, dy: Float, slop: Float, minSwipe: Float): Result {
        if (abs(inward) < slop && abs(dy) < slop) return Result.Tap
        if (inward >= minSwipe && abs(dy) <= inward * 2.5f) {
            val angle = Math.toDegrees(atan2(dy.toDouble(), inward.toDouble()))
            return Result.Move(
                when {
                    angle <= -DIAGONAL_DEGREES -> EdgeMove.SWIPE_IN_UP
                    angle >= DIAGONAL_DEGREES -> EdgeMove.SWIPE_IN_DOWN
                    else -> EdgeMove.SWIPE_IN
                },
            )
        }
        if (abs(dy) >= minSwipe && abs(dy) > abs(inward) * 2f) {
            return Result.Move(if (dy < 0) EdgeMove.SLIDE_UP else EdgeMove.SLIDE_DOWN)
        }
        return Result.Nothing
    }

    sealed interface Result {
        data object Tap : Result
        data object Nothing : Result
        data class Move(val move: EdgeMove) : Result
    }
}
