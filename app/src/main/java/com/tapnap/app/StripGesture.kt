package com.tapnap.app

import kotlin.math.abs

/** Classifies a touch on the status-bar strip. Pure, so it can be unit tested. */
object StripGesture {

    enum class Kind {
        /** Still deciding (finger down, hasn't moved far). */
        PENDING,

        /** Finger lifted without moving: a tap. */
        TAP,

        /** Mostly-downward drag: the user wants the notification shade. */
        SWIPE_DOWN,

        /** Any other movement: ignore. */
        OTHER,
    }

    /**
     * @param dx horizontal distance from the down position
     * @param dy vertical distance from the down position (positive = down)
     * @param slop touch slop in pixels
     * @param ended true when the finger has lifted
     */
    fun classify(dx: Float, dy: Float, slop: Float, ended: Boolean): Kind = when {
        dy > slop * 2 && dy > abs(dx) -> Kind.SWIPE_DOWN
        abs(dx) > slop || abs(dy) > slop -> Kind.OTHER
        ended -> Kind.TAP
        else -> Kind.PENDING
    }
}
