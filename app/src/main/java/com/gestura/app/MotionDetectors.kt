package com.gestura.app

import kotlin.math.abs
import kotlin.math.acos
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
 * Follows the back-and-forth of one fast movement: picks the direction of the
 * first strong sample and counts "lobes", the stretches where acceleration
 * points one way along it and then the other. One chop is about two lobes
 * (speed up, stop), two quick chops about four, and shaking more. Small
 * wobbles and impact ringing don't count: a new lobe must reach [MIN_FRACTION]
 * of the peak so far and come at least [MIN_LOBE_MS] after the last one.
 */
class Oscillation {
    private val axis = FloatArray(3)
    private var sign = 0f
    private var lastLobe = 0L
    var lobes = 0
        private set
    var peak = 0f
        private set
    var lastReversal = 0L
        private set

    fun start(t: Long, x: Float, y: Float, z: Float, mag: Float) {
        axis[0] = x / mag; axis[1] = y / mag; axis[2] = z / mag
        sign = 1f
        lobes = 1
        lastLobe = t
        lastReversal = t
        peak = mag
    }

    /** Returns true when this sample starts a new lobe. */
    fun update(t: Long, x: Float, y: Float, z: Float, mag: Float, floor: Float): Boolean {
        peak = max(peak, mag)
        val along = x * axis[0] + y * axis[1] + z * axis[2]
        if (abs(along) < max(floor, peak * MIN_FRACTION)) return false
        val s = sign(along)
        if (s == sign || t - lastLobe < MIN_LOBE_MS) return false
        sign = s
        lobes++
        lastLobe = t
        lastReversal = t
        return true
    }

    companion object {
        const val MIN_FRACTION = 0.3f
        const val MIN_LOBE_MS = 40L
    }
}

/** Largest rotation rate about each axis during a movement (rad/s). */
class RotationPeak {
    private val peak = FloatArray(3)

    fun clear() = peak.fill(0f)

    fun update(x: Float, y: Float, z: Float) {
        peak[0] = max(peak[0], abs(x)); peak[1] = max(peak[1], abs(y)); peak[2] = max(peak[2], abs(z))
    }

    /** Mostly turning about the long (y) axis, at least [rate]: a twist of the wrist. */
    fun isTwist(rate: Float) = peak[1] >= rate && peak[1] >= TWIST_DOMINANCE * max(peak[0], peak[2])

    companion object {
        const val TWIST_DOMINANCE = 1.2f
    }
}

/**
 * Chop-chop: two short, forceful movements of the phone in quick succession.
 * Fed linear acceleration (gravity removed) and, when it runs, the gyroscope.
 *
 * A "burst" is acceleration above [threshold] that may dip while the arm turns
 * around. Fast chops run together into one burst of four or five lobes
 * ([Oscillation]); gentler ones are two bursts of up to three lobes each with a
 * calm moment between. Very short bursts (knocks, bumps) are ignored; long
 * ones (swinging, car turns), shaking (six lobes or more) and twisting cancel.
 */
class ChopDetector {
    var threshold = 17f

    /** A burst that mostly turns about the long axis at this rate is a twist, not a chop. */
    var twistRate = Float.MAX_VALUE

    /** Peak of the last burst relative to [threshold], for the live tester. */
    var lastStrength = 0f
        private set

    private val wave = Oscillation()
    private val rotation = RotationPeak()
    private var inBurst = false
    private var burstStart = 0L
    private var lastAbove = 0L
    private var lastSample = 0L
    private var activeMs = 0L

    private var strokes = 0
    private var lastStrokeStart = 0L
    private var lastBurstEnd = 0L
    private var tainted = false
    private var fired = false

    fun gyro(x: Float, y: Float, z: Float) {
        if (inBurst) rotation.update(x, y, z)
    }

    /** Returns true once when a chop-chop completes. */
    fun update(t: Long, x: Float, y: Float, z: Float): Boolean {
        val mag = sqrt(x * x + y * y + z * z)
        if (mag >= threshold) {
            if (!inBurst) {
                inBurst = true
                burstStart = t
                activeMs = 0
                rotation.clear()
                wave.start(t, x, y, z, mag)
            } else {
                activeMs += (t - lastSample).coerceAtMost(MAX_STEP_MS)
            }
            lastAbove = t
        } else if (inBurst) {
            if (mag >= threshold * ACTIVE_FRACTION) activeMs += (t - lastSample).coerceAtMost(MAX_STEP_MS)
            if (mag >= max(threshold * HOLD_FRACTION, wave.peak * PEAK_HOLD_FRACTION)) {
                lastAbove = t
            } else if (t - lastAbove >= BURST_GAP_MS) {
                endBurst()
            }
        }
        lastSample = t
        if (inBurst) wave.update(t, x, y, z, mag, threshold * LOBE_FRACTION)

        if (inBurst || strokes == 0 && !tainted) return false
        val quiet = t - lastBurstEnd
        if (quiet >= EPISODE_END_MS) {
            reset()
            return false
        }
        if (!fired && !tainted && strokes == 2 && quiet >= CONFIRM_QUIET_MS) {
            fired = true
            return true
        }
        return false
    }

    private fun endBurst() {
        inBurst = false
        lastStrength = wave.peak / threshold
        if (activeMs < MIN_ACTIVE_MS) return // a knock or bump, not a chop
        lastBurstEnd = lastAbove
        val lobes = wave.lobes
        if (lastAbove - burstStart > MAX_BURST_MS || lobes >= SHAKE_LOBES || rotation.isTwist(twistRate)) {
            tainted = true
            return
        }
        if (lobes >= DOUBLE_LOBES) {
            // Both chops in one go.
            if (strokes == 0) strokes = 2 else tainted = true
            lastStrokeStart = burstStart
            return
        }
        if (strokes > 0 && burstStart - lastStrokeStart < MIN_GAP_MS) return // the same chop's rebound
        if (strokes > 0 && burstStart - lastStrokeStart > MAX_GAP_MS) strokes = 0
        strokes++
        if (strokes > 2) tainted = true
        lastStrokeStart = burstStart
    }

    fun reset() {
        inBurst = false
        strokes = 0
        tainted = false
        fired = false
    }

    companion object {
        const val HOLD_FRACTION = 0.35f
        const val PEAK_HOLD_FRACTION = 0.12f
        const val ACTIVE_FRACTION = 0.5f
        const val LOBE_FRACTION = 0.5f
        const val BURST_GAP_MS = 80L
        const val MAX_STEP_MS = 20L
        const val MIN_ACTIVE_MS = 60L
        const val MAX_BURST_MS = 1100L
        const val DOUBLE_LOBES = 4
        const val SHAKE_LOBES = 6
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
    private var lastSpike = Long.MIN_VALUE / 2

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
        val az = abs(hz)
        val spike = az >= threshold && az >= DOMINANCE * max(abs(hx), abs(hy))
        // A knock jolts the phone a little. For a moment after one only a strong movement
        // counts, or the second knock would look like the phone being moved about.
        val moving = sqrt(m[0] * m[0] + m[1] * m[1] + m[2] * m[2])
        if (moving > MOVING && (moving > JOLT || !spike && t - lastSpike > SETTLE_MS)) lastMoving = t

        if (spike) {
            lastSpike = t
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
        val first = spikes.first()
        spikes.clear()
        if (lastMoving >= first) return 0 // the phone was moving about, not held for knocks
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
        /** After a knock, movement up to [JOLT] (m/s², smoothed) is its own jolt for this long. */
        const val SETTLE_MS = 300L
        const val JOLT = 6f
        const val MIN_GAP_MS = 90L
        const val MAX_GAP_MS = 500L
        const val DECIDE_FAST_MS = 60L

        /** Sensitivity 0 → 7 m/s², 100 → 1.5 m/s² (high-passed z spike). */
        fun thresholdFor(sensitivity: Int) = sensitivityToThreshold(sensitivity, 7f, 1.5f)
    }
}

/**
 * Shake: several fast back-and-forth movements along one direction. Fed
 * linear acceleration and, when it runs, the gyroscope. Needs [REVERSALS]
 * direction changes ([Oscillation]), each within [MAX_REVERSAL_GAP_MS] of the
 * previous one, so walking, single jolts, the ringing after a bump and a
 * chop-chop (at most four) don't count. Twisting the wrist back and forth
 * doesn't count either.
 */
class ShakeDetector {
    var threshold = 15f

    /** Movement that mostly turns about the long axis at this rate is a twist. */
    var twistRate = Float.MAX_VALUE

    var lastStrength = 0f
        private set

    private val wave = Oscillation()
    private val rotation = RotationPeak()
    private var active = false
    private var cooldownUntil = 0L

    fun gyro(x: Float, y: Float, z: Float) {
        if (active) rotation.update(x, y, z)
    }

    fun update(t: Long, x: Float, y: Float, z: Float): Boolean {
        if (active && t - wave.lastReversal > MAX_REVERSAL_GAP_MS) active = false
        val mag = sqrt(x * x + y * y + z * z)
        if (!active) {
            if (mag < threshold) return false
            lastStrength = mag / threshold
            active = true
            rotation.clear()
            wave.start(t, x, y, z, mag)
            return false
        }
        if (mag >= threshold) lastStrength = max(lastStrength, mag / threshold)
        if (!wave.update(t, x, y, z, mag, threshold * ALONG_FRACTION)) return false
        if (wave.lobes - 1 < REVERSALS || t < cooldownUntil) return false
        active = false
        if (rotation.isTwist(twistRate)) return false
        cooldownUntil = t + COOLDOWN_MS
        return true
    }

    fun reset() {
        active = false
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
 * Put away in a pocket or bag: the proximity sensor stays covered for [delayMs]
 * with the screen on. A thumb resting over the sensor while using the phone
 * mustn't lock it, so this also needs:
 *  - no use of the screen (touches, scrolls) from [USE_GUARD_MS] before the
 *    cover until the decision, and
 *  - the phone to have moved the way putting it away does around the moment it
 *    was covered: turned by [TURN_DEGREES] or more, or jolted by [JOLT] or more.
 * Without accelerometer samples only the first rule applies.
 */
class PocketDetector {
    var delayMs = 2000L

    private val gravity = LowPass(GRAVITY_TAU_MS)
    private class Tilt(val t: Long, val x: Float, val y: Float, val z: Float)

    /** Gravity direction every [HISTORY_STEP_MS], for the last [HISTORY_MS]. */
    private val history = ArrayDeque<Tilt>()
    private var lastAccel = NEVER
    private var lastJolt = NEVER
    private var lastUse = NEVER
    private var coveredAt = -1L

    fun accel(t: Long, x: Float, y: Float, z: Float) {
        val g = gravity.update(t, x, y, z)
        val lx = x - g[0]; val ly = y - g[1]; val lz = z - g[2]
        if (lastAccel != NEVER && sqrt(lx * lx + ly * ly + lz * lz) >= JOLT) lastJolt = t
        lastAccel = t
        val newest = history.lastOrNull()
        if (newest == null || t - newest.t >= HISTORY_STEP_MS) {
            history.addLast(Tilt(t, g[0], g[1], g[2]))
            while (t - history.first().t > HISTORY_MS) history.removeFirst()
        }
    }

    /** The screen was touched, scrolled or changed at [t]. */
    fun onUse(t: Long) {
        lastUse = t
    }

    fun proximity(t: Long, near: Boolean) {
        coveredAt = if (!near) -1L else if (coveredAt < 0) t else coveredAt
    }

    /** Call once [delayMs] has passed since the cover began. */
    fun shouldLock(t: Long): Boolean {
        val since = coveredAt
        if (since < 0 || t - since < delayMs) return false
        if (lastUse >= since - USE_GUARD_MS) return false
        if (t - lastAccel > NO_DATA_MS) return true // accelerometer off: can't judge movement
        if (lastJolt in since - MOVE_WINDOW_MS..since + MOVE_WINDOW_AFTER_MS) return true
        val now = gravity.value
        return history.any { h ->
            h.t in since - MOVE_WINDOW_MS..since && angleDegrees(h, now) >= TURN_DEGREES
        }
    }

    private fun angleDegrees(h: Tilt, g: FloatArray): Float {
        val a = sqrt(h.x * h.x + h.y * h.y + h.z * h.z)
        val b = sqrt(g[0] * g[0] + g[1] * g[1] + g[2] * g[2])
        if (a < 1f || b < 1f) return 0f
        val cos = ((h.x * g[0] + h.y * g[1] + h.z * g[2]) / (a * b)).coerceIn(-1f, 1f)
        return Math.toDegrees(acos(cos).toDouble()).toFloat()
    }

    fun reset() {
        gravity.reset()
        history.clear()
        lastAccel = NEVER
        lastJolt = NEVER
        coveredAt = -1L
    }

    companion object {
        private const val NEVER = Long.MIN_VALUE / 2
        const val GRAVITY_TAU_MS = 250f
        const val HISTORY_STEP_MS = 100L
        const val HISTORY_MS = 6000L
        const val USE_GUARD_MS = 1000L
        const val MOVE_WINDOW_MS = 1500L
        const val MOVE_WINDOW_AFTER_MS = 500L
        const val TURN_DEGREES = 30f
        const val JOLT = 6f
        const val NO_DATA_MS = 1000L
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
