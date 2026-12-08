package com.gestura.app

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

        /** Mostly-sideways drag with brightness sliding on: adjust brightness. */
        SLIDE,

        /** Any other movement: ignore. */
        OTHER,
    }

    /**
     * @param dx horizontal distance from the down position
     * @param dy vertical distance from the down position (positive = down)
     * @param slop touch slop in pixels
     * @param ended true when the finger has lifted
     * @param slideEnabled sideways drags adjust brightness
     */
    fun classify(dx: Float, dy: Float, slop: Float, ended: Boolean, slideEnabled: Boolean = false): Kind = when {
        dy > slop * 2 && dy > abs(dx) -> Kind.SWIPE_DOWN
        slideEnabled && abs(dx) > slop * 2 && abs(dx) > abs(dy) * 1.5f -> Kind.SLIDE
        // A slow pull-down passes through (slop, 2*slop] on its way; keep
        // waiting while the finger is still down and heading mostly downward.
        !ended && dy > 0 && dy > abs(dx) -> Kind.PENDING
        // Same for a slow sideways slide.
        slideEnabled && !ended && abs(dx) > abs(dy) -> Kind.PENDING
        abs(dx) > slop || abs(dy) > slop -> Kind.OTHER
        ended -> Kind.TAP
        else -> Kind.PENDING
    }
}
