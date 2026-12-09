package com.gestura.app

/**
 * Turns raw accelerometer and gyroscope samples into gestures, exactly as the phone
 * does: gravity is filtered out for the movement gestures, and each switched-on
 * detector sees every sample. Pure Kotlin, so recorded sensor traces can be replayed
 * through it in unit tests ([MotionHub] feeds it live samples on its sensor thread).
 */
class MotionProcessor {

    /** Which detectors run. Set by [MotionHub] from the settings. */
    data class Enabled(
        val chop: Boolean = false,
        val twist: Boolean = false,
        val backTap: Boolean = false,
        val shake: Boolean = false,
        val flip: Boolean = false,
        /** Put away by turning face down: only with the screen on, and not while testing a gesture. */
        val putAwayFaceDown: Boolean = false,
        /** Put away in a pocket: movement is judged when the proximity sensor is covered. */
        val putAwayPocket: Boolean = false,
    )

    var enabled = Enabled()

    val gravity = LowPass(GRAVITY_TAU_MS)
    val chop = ChopDetector()
    val twist = TwistDetector()
    val backTap = BackTapDetector()
    val shake = ShakeDetector()
    val flip = FlipDetector()
    val putAway = FlipDetector()
    val pocket = PocketDetector()

    /** Smoothed hand movement, to tell a swing of the phone from a tap on it. */
    private val movement = LowPass(MOVEMENT_TAU_MS)

    /** Last time the phone was swung or shaken hard (sample time), or [Long.MIN_VALUE]. */
    @Volatile var lastSwing = Long.MIN_VALUE
        private set

    /** One accelerometer sample (m/s², including gravity) at [t] ms. */
    fun accel(t: Long, x: Float, y: Float, z: Float, emit: (MotionHub.Gesture) -> Unit) {
        val e = enabled
        val g = gravity.update(t, x, y, z)
        val lx = x - g[0]
        val ly = y - g[1]
        val lz = z - g[2]
        val m = movement.update(t, lx, ly, lz)
        if (m[0] * m[0] + m[1] * m[1] + m[2] * m[2] >= SWING * SWING) lastSwing = t
        if (e.chop && chop.update(t, lx, ly, lz)) emit(MotionHub.Gesture.CHOP)
        if (e.shake && shake.update(t, lx, ly, lz)) emit(MotionHub.Gesture.SHAKE)
        if (e.backTap) {
            when (backTap.update(t, x, y, z)) {
                2 -> emit(MotionHub.Gesture.BACK_TAP_2)
                3 -> emit(MotionHub.Gesture.BACK_TAP_3)
            }
        }
        if (e.flip) {
            when (flip.update(t, x, y, z)) {
                FlipDetector.Event.FACE_DOWN -> emit(MotionHub.Gesture.FLIP_DOWN)
                FlipDetector.Event.FACE_UP -> emit(MotionHub.Gesture.FLIP_UP)
                FlipDetector.Event.NONE -> Unit
            }
        }
        if (e.putAwayFaceDown && putAway.update(t, x, y, z) == FlipDetector.Event.FACE_DOWN) {
            emit(MotionHub.Gesture.PUT_AWAY)
        }
        if (e.putAwayPocket) pocket.accel(t, x, y, z)
    }

    /** One gyroscope sample (rad/s) at [t] ms. */
    fun gyro(t: Long, x: Float, y: Float, z: Float, emit: (MotionHub.Gesture) -> Unit) {
        val e = enabled
        if (e.chop) chop.gyro(x, y, z)
        if (e.shake) shake.gyro(x, y, z)
        if (e.twist && twist.update(t, x, y, z)) {
            chop.reset() // the same wrist movement must not also count as a chop
            emit(MotionHub.Gesture.TWIST)
        }
    }

    fun reset() {
        gravity.reset()
        movement.reset()
        chop.reset()
        twist.reset()
        backTap.reset()
        shake.reset()
        flip.reset()
        putAway.reset()
        pocket.reset()
    }

    companion object {
        const val GRAVITY_TAU_MS = 250f
        const val MOVEMENT_TAU_MS = 80f

        /** Smoothed movement (m/s²) a swing reaches; taps and knocks on the phone stay well below. */
        const val SWING = 6f
    }
}
