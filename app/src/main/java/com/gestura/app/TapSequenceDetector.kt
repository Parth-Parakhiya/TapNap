package com.gestura.app

/**
 * Pure tap-sequence logic, kept free of Android types so it can be unit tested.
 *
 * Input is a stream of finger-down times plus "UI activity" times (the
 * launcher or system UI reporting a click, scroll or screen change). Each
 * down continues the current sequence if it comes within the timeout of the
 * previous down and no UI activity happened in between; activity means the
 * touch was a swipe, an icon tap, or something else that is not a tap on
 * empty space. [onDown] returns the tap count so far (1, 2, 3 …).
 */
class TapSequenceDetector {

    private var count = 0
    private var lastDownAt = 0L
    private var lastActivityAt = Long.MIN_VALUE

    /** Registers a finger-down at [at] and returns the tap count of the current sequence. */
    fun onDown(at: Long, timeoutMs: Long, maxTaps: Int): Int {
        val continues = count in 1 until maxTaps &&
            at - lastDownAt in 0..timeoutMs &&
            lastActivityAt < lastDownAt
        count = if (continues) count + 1 else 1
        lastDownAt = at
        return count
    }

    fun onUiActivity(at: Long) {
        lastActivityAt = at
    }

    /** True if no UI activity was reported at or after [at]. */
    fun quietSince(at: Long): Boolean = lastActivityAt < at

    fun reset() {
        count = 0
    }
}
