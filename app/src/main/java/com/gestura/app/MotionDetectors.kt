package com.gestura.app

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sign
import kotlin.math.sqrt

/*
 * Motion gesture detectors. Pure Kotlin (no Android types) so each one can be
 * unit-tested with recorded or synthetic sensor traces. Times are in
 * milliseconds; accelerations in m/s²; rotation rates in rad/s. Axes follow
 * Android's sensor frame: x to the right, y up the screen, z out of the screen.
 *
 * Each detector is Gestura's own design, written from how the gestures behave
 * for the user, not from any other app's code.
 */

/** First-order low-pass filter with a time constant, tolerant of uneven sample rates. */
class LowPass(private val tauMs: Float) {
    val value = FloatArray(3)
    private var last = 0L
    private var ready = false

    fun update(t: Long, x: Float, y: Float, z: Float): FloatArray {
        if (!ready) {
            value[0] = x; value[1] = y; value[2] = z
            last = t
            ready = true
            return value
        }
        val dt = (t - last).coerceIn(0L, 250L).toFloat()
        last = t
        val a = dt / (tauMs + dt)
        value[0] += a * (x - value[0])
        value[1] += a * (y - value[1])
        value[2] += a * (z - value[2])
        return value
    }

    fun reset() {
        ready = false
    }
}

/** Maps a 0–100 sensitivity to a threshold: higher sensitivity, lower threshold. */
fun sensitivityToThreshold(sensitivity: Int, atLeast: Float, atMost: Float): Float {
    val s = sensitivity.coerceIn(0, 100) / 100f
    return atLeast + (atMost - atLeast) * s
}

/**
 * Chop-chop: two short, forceful movements of the phone in quick succession,
 * with a calm moment between them. Fed linear acceleration (gravity removed).
 *
 * Each chop is a "burst": acceleration above [threshold], which may dip
 * briefly while the arm decelerates. Bursts that last too long (swinging,
 * car turns) or come in threes and more (shaking) cancel the sequence.
 */
class ChopDetector {
    var threshold = 16f

    /** Rotation about the long axis above this (twisting) disqualifies a burst. */
    var maxTwistRate = Float.MAX_VALUE

    /** Peak of the last burst relative to [threshold], for the live tester. */
    var lastStrength = 0f
        private set

    private var inBurst = false
    private var burstStart = 0L
    private var lastAbove = 0L
    private var burstPeak = 0f
    private var burstTwist = 0f

    private val starts = ArrayList<Long>(4)
    private var lastBurstEnd = 0L
    private var tainted = false
    private var fired = false

    /** Rotation rate about the phone's long (y) axis, if a gyroscope is running. */
    fun gyro(rateY: Float) {
        if (inBurst) burstTwist = max(burstTwist, abs(rateY))
    }

    /** Returns true once when a chop-chop completes. */
    fun update(t: Long, x: Float, y: Float, z: Float): Boolean {
        val mag = sqrt(x * x + y * y + z * z)
        if (mag >= threshold) {
            if (!inBurst) {
                inBurst = true
                burstStart = t
                burstPeak = 0f
                burstTwist = 0f
            }
            lastAbove = t
            burstPeak = max(burstPeak, mag)
        } else if (inBurst) {
            if (mag >= threshold * HOLD_FRACTION) {
                lastAbove = t
            } else if (t - lastAbove >= BURST_GAP_MS) {
                endBurst()
            }
        }

        if (inBurst || starts.isEmpty() && !tainted) return false
        val quiet = t - lastBurstEnd
        if (quiet >= EPISODE_END_MS) {
            reset()
            return false
        }
        if (!fired && !tainted && starts.size == 2 && quiet >= CONFIRM_QUIET_MS) {
            fired = true
            return true
        }
        return false
    }

    private fun endBurst() {
        inBurst = false
        lastBurstEnd = lastAbove
        lastStrength = burstPeak / threshold
        val duration = lastAbove - burstStart
        if (duration > MAX_BURST_MS || burstTwist > maxTwistRate) {
            tainted = true
            return
        }
        val previous = starts.lastOrNull()
        when {
            previous == null -> starts += burstStart
            burstStart - previous < MIN_GAP_MS -> Unit // the same chop's rebound
            burstStart - previous > MAX_GAP_MS -> {
                starts.clear()
                starts += burstStart
            }
            else -> {
                starts += burstStart
                if (starts.size > 2) tainted = true
            }
        }
    }

    fun reset() {
        inBurst = false
        starts.clear()
        tainted = false
        fired = false
    }

    companion object {
        const val HOLD_FRACTION = 0.35f
        const val BURST_GAP_MS = 80L
        const val MAX_BURST_MS = 450L
        const val MIN_GAP_MS = 150L
        const val MAX_GAP_MS = 900L
        const val CONFIRM_QUIET_MS = 220L
        const val EPISODE_END_MS = 700L

        /** Sensitivity 0 → 24 m/s², 100 → 10 m/s². */
        fun thresholdFor(sensitivity: Int) = sensitivityToThreshold(sensitivity, 24f, 10f)
    }
}

/**
 * Twist twice: turn the wrist back and forth quickly, rotating the phone about
 * its long (y) axis. Fed gyroscope rates. Fires after at least three
 * alternating half-turns (away, back, away…) followed by a short pause.
 */
class TwistDetector {
    var threshold = 6.5f

    var lastStrength = 0f
        private set

    private var sign = 0f
    private var halves = 0
    private var lastAbove = 0L
    private var peak = 0f
    private var fired = false

    fun update(t: Long, x: Float, y: Float, z: Float): Boolean {
        val ay = abs(y)
        val dominant = ay >= DOMINANCE * max(abs(x), abs(z))
        if (ay >= threshold && dominant) {
            val s = sign(y)
            if (halves > 0 && t - lastAbove > MAX_HALF_GAP_MS) {
                halves = 0
                fired = false
                sign = 0f
            }
            if (s != sign) {
                halves++
                sign = s
            }
            lastAbove = t
            peak = max(peak, ay)
            lastStrength = peak / threshold
            return false
        }
        if (halves == 0) return false
        val quiet = t - lastAbove
        if (quiet > EPISODE_END_MS) {
            halves = 0
            sign = 0f
            peak = 0f
            fired = false
            return false
        }
        if (!fired && halves >= MIN_HALVES && quiet >= CONFIRM_QUIET_MS) {
            fired = true
            return true
        }
        return false
    }

    /** Currently mid-twist (lets the chop detector ignore the same movement). */
    fun isTwisting(t: Long): Boolean = halves > 0 && t - lastAbove < EPISODE_END_MS

    fun reset() {
        halves = 0
        sign = 0f
        peak = 0f
        fired = false
    }

    companion object {
        const val DOMINANCE = 1.2f
        const val MAX_HALF_GAP_MS = 450L
        const val MIN_HALVES = 3
        const val CONFIRM_QUIET_MS = 200L
        const val EPISODE_END_MS = 600L

        /** Sensitivity 0 → 10 rad/s, 100 → 3.5 rad/s. */
        fun thresholdFor(sensitivity: Int) = sensitivityToThreshold(sensitivity, 10f, 3.5f)
    }
}

/**
 * Back tap: knocks on the back of the phone show up as sharp, very short
 * spikes on the z axis while the phone is otherwise held still. Taps on the
 * screen look the same, so any spike near a screen touch ([onTouch]) is
 * ignored. Returns the number of taps (2 or 3) once a sequence ends.
 */
class BackTapDetector {
    var threshold = 4f
    var maxTaps = 2

    var lastStrength = 0f
        private set

    private val impulse = LowPass(IMPULSE_TAU_MS)
    private val gravity = LowPass(GRAVITY_TAU_MS)
    private val movement = LowPass(MOVEMENT_TAU_MS)

    private val spikes = ArrayList<Long>(4)
    private var lastTouch = Long.MIN_VALUE / 2
    private var lastMoving = Long.MIN_VALUE / 2

    /** A finger touched the screen at [t] (same clock as the sensor samples). */
    fun onTouch(t: Long) {
        lastTouch = t
        spikes.clear()
    }

    fun update(t: Long, x: Float, y: Float, z: Float): Int {
        val slow = impulse.update(t, x, y, z)
        val hx = x - slow[0]
        val hy = y - slow[1]
        val hz = z - slow[2]
        val g = gravity.update(t, x, y, z)
        val m = movement.update(t, x - g[0], y - g[1], z - g[2])
        if (sqrt(m[0] * m[0] + m[1] * m[1] + m[2] * m[2]) > MOVING) lastMoving = t

        val az = abs(hz)
        if (az >= threshold && az >= DOMINANCE * max(abs(hx), abs(hy))) {
            lastStrength = az / threshold
            val last = spikes.lastOrNull()
            val accept = t - lastTouch > TOUCH_GUARD_MS &&
                t - lastMoving > STILL_BEFORE_MS &&
                (last == null || t - last >= MIN_GAP_MS)
            if (last != null && t - last > MAX_GAP_MS) spikes.clear()
            if (accept && (last == null || t - last >= MIN_GAP_MS)) spikes += t
            return 0
        }

        val last = spikes.lastOrNull() ?: return 0
        val wait = if (spikes.size >= maxTaps) DECIDE_FAST_MS else MAX_GAP_MS
        if (t - last <= wait) return 0
        val n = spikes.size
        spikes.clear()
        if (t - lastTouch <= TOUCH_GUARD_MS) return 0 // a touch arrived late
        return if (n in 2..maxTaps) n else 0
    }

    fun reset() {
        spikes.clear()
        impulse.reset()
        gravity.reset()
        movement.reset()
    }

    companion object {
        const val IMPULSE_TAU_MS = 15f
        const val GRAVITY_TAU_MS = 400f
        const val MOVEMENT_TAU_MS = 80f
        const val MOVING = 2.5f
        const val DOMINANCE = 1.3f
        const val TOUCH_GUARD_MS = 150L
        const val STILL_BEFORE_MS = 250L
        const val MIN_GAP_MS = 90L
        const val MAX_GAP_MS = 500L
        const val DECIDE_FAST_MS = 60L

        /** Sensitivity 0 → 7 m/s², 100 → 1.5 m/s² (high-passed z spike). */
        fun thresholdFor(sensitivity: Int) = sensitivityToThreshold(sensitivity, 7f, 1.5f)
    }
}

/**
 * Shake: several fast back-and-forth movements along one direction. Fed
 * linear acceleration. Needs [REVERSALS] direction changes, each within
 * [MAX_REVERSAL_GAP_MS] of the previous one, so walking and single jolts
 * don't count.
 */
class ShakeDetector {
    var threshold = 15f

    var lastStrength = 0f
        private set

    private val axis = FloatArray(3)
    private var lastSign = 0f
    private var lastReversal = 0L
    private var count = 0
    private var cooldownUntil = 0L

    fun update(t: Long, x: Float, y: Float, z: Float): Boolean {
        if (count > 0 && t - lastReversal > MAX_REVERSAL_GAP_MS) count = 0
        val mag = sqrt(x * x + y * y + z * z)
        if (mag < threshold) return false
        lastStrength = mag / threshold
        if (count == 0) {
            axis[0] = x / mag; axis[1] = y / mag; axis[2] = z / mag
            lastSign = 1f
            lastReversal = t
            count = 1
            return false
        }
        val along = x * axis[0] + y * axis[1] + z * axis[2]
        if (abs(along) < threshold * ALONG_FRACTION) return false
        val s = sign(along)
        if (s != lastSign) {
            lastSign = s
            lastReversal = t
            count++
            if (count >= REVERSALS && t >= cooldownUntil) {
                count = 0
                cooldownUntil = t + COOLDOWN_MS
                return true
            }
        }
        return false
    }

    fun reset() {
        count = 0
    }

    companion object {
        const val REVERSALS = 5
        const val MAX_REVERSAL_GAP_MS = 320L
        const val ALONG_FRACTION = 0.7f
        const val COOLDOWN_MS = 1500L

        /** Sensitivity 0 → 26 m/s², 100 → 11 m/s². */
        fun thresholdFor(sensitivity: Int) = sensitivityToThreshold(sensitivity, 26f, 11f)
    }
}

/**
 * Face-down: the screen faces the floor (gravity along −z) and the phone is
 * still for [holdMs]. Reports FACE_DOWN once, then FACE_UP when it is picked
 * up. Works with slow, batched samples (screen off).
 */
class FlipDetector {
    enum class Event { NONE, FACE_DOWN, FACE_UP }

    var holdMs = 1500L

    var isFaceDown = false
        private set

    private val gravity = LowPass(GRAVITY_TAU_MS)
    private var downSince = -1L
    private var upSince = -1L

    fun update(t: Long, x: Float, y: Float, z: Float): Event {
        val g = gravity.update(t, x, y, z)
        val shaking = abs(sqrt(x * x + y * y + z * z) - EARTH) > STILL_TOLERANCE
        if (!isFaceDown) {
            val down = g[2] < DOWN_Z && hypot(g[0], g[1]) < FLAT_XY
            if (down && !shaking) {
                if (downSince < 0) downSince = t
                if (t - downSince >= holdMs) {
                    isFaceDown = true
                    upSince = -1
                    return Event.FACE_DOWN
                }
            } else {
                downSince = -1
            }
        } else {
            if (g[2] > UP_Z) {
                if (upSince < 0) upSince = t
                if (t - upSince >= UP_CONFIRM_MS) {
                    isFaceDown = false
                    downSince = -1
                    return Event.FACE_UP
                }
            } else {
                upSince = -1
            }
        }
        return Event.NONE
    }

    fun reset() {
        isFaceDown = false
        downSince = -1
        upSince = -1
        gravity.reset()
    }

    companion object {
        const val EARTH = 9.81f
        const val GRAVITY_TAU_MS = 250f
        const val DOWN_Z = -8.3f
        const val FLAT_XY = 3.5f
        const val UP_Z = -6.5f
        const val STILL_TOLERANCE = 2.5f
        const val UP_CONFIRM_MS = 300L
    }
}

/**
 * Hand over the proximity sensor (near the earpiece): a quick wave, two waves,
 * or covering it for a moment. Fed near/far changes; call [tick] regularly so
 * a single wave can be reported once no second wave follows.
 */
class WaveDetector {
    enum class Event { NONE, WAVE, WAVE_TWICE, COVER_HOLD }

    /** When false, a single wave is reported straight away. */
    var doubleEnabled = true

    private var nearAt = -1L
    private var waves = 0
    private var lastWaveEnd = 0L

    fun onProximity(t: Long, near: Boolean): Event {
        if (near) {
            if (nearAt < 0) nearAt = t
            return Event.NONE
        }
        if (nearAt < 0) return Event.NONE
        val held = t - nearAt
        nearAt = -1
        return when {
            held < MIN_WAVE_MS -> Event.NONE
            held <= MAX_WAVE_MS -> {
                waves++
                lastWaveEnd = t
                when {
                    !doubleEnabled -> {
                        waves = 0
                        Event.WAVE
                    }
                    waves >= 2 -> {
                        waves = 0
                        Event.WAVE_TWICE
                    }
                    else -> Event.NONE
                }
            }
            held in HOLD_MIN_MS..HOLD_MAX_MS -> {
                waves = 0
                Event.COVER_HOLD
            }
            else -> {
                waves = 0 // in a pocket or bag, then taken out: not a gesture
                Event.NONE
            }
        }
    }

    fun tick(t: Long): Event {
        if (waves == 1 && nearAt < 0 && t - lastWaveEnd > SECOND_WAVE_WAIT_MS) {
            waves = 0
            return Event.WAVE
        }
        return Event.NONE
    }

    /** A single wave is waiting to see whether a second one follows. */
    val isWaiting: Boolean get() = waves > 0 || nearAt >= 0

    fun reset() {
        nearAt = -1
        waves = 0
    }

    companion object {
        const val MIN_WAVE_MS = 40L
        const val MAX_WAVE_MS = 900L
        const val HOLD_MIN_MS = 1200L
        const val HOLD_MAX_MS = 3500L
        const val SECOND_WAVE_WAIT_MS = 700L
    }
}

/**
 * Android's perceptual brightness curve (the one its brightness slider uses),
 * so sliding along the status bar feels even across the range.
 */
object BrightnessCurve {
    private const val R = 0.5f
    private const val A = 0.17883277f
    private const val B = 0.28466892f
    private const val C = 0.55991073f

    /** Linear brightness 0..1 → slider position 0..1. */
    fun linearToGamma(linear: Float): Float {
        val v = linear.coerceIn(0f, 1f) * 12f
        val g = if (v <= 1f) R * sqrt(v) else A * ln(v - B) + C
        return g.coerceIn(0f, 1f)
    }

    /** Slider position 0..1 → linear brightness 0..1. */
    fun gammaToLinear(gamma: Float): Float {
        val g = gamma.coerceIn(0f, 1f)
        val v = if (g <= R) (g / R) * (g / R) else exp((g - C) / A) + B
        return (v / 12f).coerceIn(0f, 1f)
    }
}
