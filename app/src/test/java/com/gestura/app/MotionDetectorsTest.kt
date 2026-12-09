package com.gestura.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Synthetic sensor traces: each test feeds samples the way the sensor would. */
class MotionDetectorsTest {

    private class Sample(val t: Long, val x: Float, val y: Float, val z: Float)

    /** Builds a trace sampled every [stepMs] from 0 until [untilMs]. */
    private fun trace(untilMs: Long, stepMs: Long = 10, f: (Long) -> Triple<Float, Float, Float>): List<Sample> =
        (0..untilMs step stepMs).map { t -> f(t).let { (x, y, z) -> Sample(t, x, y, z) } }

    /** One quick chop along y starting at [start]: 150 ms, one full sine cycle. */
    private fun chop(t: Long, start: Long, peak: Float = 25f): Float {
        val dt = t - start
        return if (dt in 0..150) peak * sin(2 * PI * dt / 150.0).toFloat() else 0f
    }

    private fun countChops(samples: List<Sample>, gyroY: (Long) -> Float = { 0f }): Int {
        val d = ChopDetector().apply { threshold = 16f; twistRate = 5f }
        return samples.count { s ->
            d.gyro(0f, gyroY(s.t), 0f)
            d.update(s.t, s.x, s.y, s.z)
        }
    }

    @Test
    fun chopChopFiresOnce() {
        val s = trace(2000) { t -> Triple(0f, chop(t, 200) + chop(t, 650), 0f) }
        assertEquals(1, countChops(s))
    }

    @Test
    fun singleChopDoesNothing() {
        val s = trace(2000) { t -> Triple(0f, chop(t, 200), 0f) }
        assertEquals(0, countChops(s))
    }

    @Test
    fun rapidChopsAreShakingNotChopping() {
        val s = trace(2500) { t -> Triple(0f, chop(t, 200) + chop(t, 450) + chop(t, 700) + chop(t, 950), 0f) }
        assertEquals(0, countChops(s))
    }

    @Test
    fun walkingDoesNotChop() {
        val s = trace(5000) { t -> Triple(0f, 5f * sin(2 * PI * t / 500.0).toFloat(), 3f) }
        assertEquals(0, countChops(s))
    }

    @Test
    fun longSwingDoesNotChop() {
        val s = trace(2000) { t -> Triple(if (t in 200..900) 20f else 0f, 0f, 0f) + Triple(0f, chop(t, 1100), 0f) }
        assertEquals(0, countChops(s))
    }

    @Test
    fun twistingIsNotChopping() {
        val s = trace(2000) { t -> Triple(0f, chop(t, 200) + chop(t, 650), 0f) }
        assertEquals(0, countChops(s) { 8f })
    }

    private operator fun Triple<Float, Float, Float>.plus(o: Triple<Float, Float, Float>) =
        Triple(first + o.first, second + o.second, third + o.third)

    // ---- twist ----------------------------------------------------------------------

    private fun countTwists(samples: List<Sample>): Int {
        val d = TwistDetector().apply { threshold = 6f }
        return samples.count { d.update(it.t, it.x, it.y, it.z) }
    }

    /** Rotation about y as a sine of [cycles] full back-and-forths, 400 ms each. */
    private fun twistTrace(cycles: Int, amplitude: Float, axis: Int = 1) = trace(2500) { t ->
        val r = if (t in 100..(100 + 400L * cycles)) amplitude * sin(2 * PI * (t - 100) / 400.0).toFloat() else 0f
        when (axis) {
            0 -> Triple(r, 0f, 0f)
            1 -> Triple(0f, r, 0f)
            else -> Triple(0f, 0f, r)
        }
    }

    @Test
    fun twistTwiceFires() = assertEquals(1, countTwists(twistTrace(cycles = 2, amplitude = 9f)))

    @Test
    fun oneTwistAndBackDoesNothing() = assertEquals(0, countTwists(twistTrace(cycles = 1, amplitude = 9f)))

    @Test
    fun gentleTurningDoesNothing() = assertEquals(0, countTwists(twistTrace(cycles = 2, amplitude = 4f)))

    @Test
    fun tiltingForwardIsNotTwisting() = assertEquals(0, countTwists(twistTrace(cycles = 2, amplitude = 9f, axis = 0)))

    // ---- back tap ----------------------------------------------------------------------

    /** Phone held still and upright-ish, with knocks on the back at [knocks] (ms). */
    private fun backTapTrace(knocks: List<Long>, wobble: Float = 0f) = trace(2000, stepMs = 2) { t ->
        val spike = if (knocks.any { t - it in 0..4 }) 12f else 0f
        val w = wobble * sin(2 * PI * t / 300.0).toFloat()
        Triple(w, 4f, 9f + spike)
    }

    private fun backTaps(samples: List<Sample>, maxTaps: Int = 2, touchAt: Long? = null): List<Int> {
        val d = BackTapDetector().apply { threshold = 4f; this.maxTaps = maxTaps }
        return samples.mapNotNull { s ->
            if (touchAt != null && s.t == touchAt) d.onTouch(s.t)
            d.update(s.t, s.x, s.y, s.z).takeIf { it > 0 }
        }
    }

    @Test
    fun doubleBackTap() = assertEquals(listOf(2), backTaps(backTapTrace(listOf(500, 750))))

    @Test
    fun singleBackTapDoesNothing() = assertEquals(emptyList<Int>(), backTaps(backTapTrace(listOf(500))))

    @Test
    fun tripleBackTap() = assertEquals(listOf(3), backTaps(backTapTrace(listOf(500, 720, 940)), maxTaps = 3))

    @Test
    fun tripleIgnoredWhenOnlyDoubleIsSet() =
        assertEquals(emptyList<Int>(), backTaps(backTapTrace(listOf(500, 720, 940)), maxTaps = 2).filter { it == 3 })

    @Test
    fun screenTouchIsNotABackTap() =
        assertEquals(emptyList<Int>(), backTaps(backTapTrace(listOf(500, 750)), touchAt = 748))

    @Test
    fun movingPhoneIsNotABackTap() =
        assertEquals(emptyList<Int>(), backTaps(backTapTrace(listOf(500, 750), wobble = 8f)))

    // ---- shake --------------------------------------------------------------------------

    private fun shakes(samples: List<Sample>): Int {
        val d = ShakeDetector().apply { threshold = 15f }
        return samples.count { d.update(it.t, it.x, it.y, it.z) }
    }

    @Test
    fun hardShakeFires() = assertEquals(1, shakes(trace(1500) { t ->
        Triple(if (t in 100..1100) 25f * sin(2 * PI * t / 250.0).toFloat() else 0f, 0f, 0f)
    }))

    @Test
    fun walkingIsNotShaking() = assertEquals(0, shakes(trace(5000) { t ->
        Triple(0f, 6f * sin(2 * PI * t / 500.0).toFloat(), 0f)
    }))

    @Test
    fun chopChopIsNotShaking() = assertEquals(0, shakes(trace(2000) { t ->
        Triple(0f, chop(t, 200) + chop(t, 650), 0f)
    }))

    // ---- flip ---------------------------------------------------------------------------

    @Test
    fun faceDownThenUp() {
        val d = FlipDetector().apply { holdMs = 1500 }
        val events = trace(6000, stepMs = 20) { t ->
            when {
                t < 1000 -> Triple(0f, 0f, 9.8f)
                t < 4000 -> Triple(0f, 0f, -9.8f)
                else -> Triple(0f, 3f, 9.3f)
            }
        }.map { d.update(it.t, it.x, it.y, it.z) }.filter { it != FlipDetector.Event.NONE }
        assertEquals(listOf(FlipDetector.Event.FACE_DOWN, FlipDetector.Event.FACE_UP), events)
    }

    @Test
    fun brieflyFaceDownIsNothing() {
        val d = FlipDetector().apply { holdMs = 1500 }
        val events = trace(3000, stepMs = 20) { t ->
            if (t in 1000..1800) Triple(0f, 0f, -9.8f) else Triple(0f, 0f, 9.8f)
        }.map { d.update(it.t, it.x, it.y, it.z) }.filter { it != FlipDetector.Event.NONE }
        assertEquals(emptyList<FlipDetector.Event>(), events)
    }

    // ---- wave -----------------------------------------------------------------------------

    private fun wave(vararg changes: Pair<Long, Boolean>, until: Long = 5000): List<WaveDetector.Event> {
        val d = WaveDetector()
        val byTime = changes.toMap()
        return (0..until step 10).flatMap { t ->
            listOfNotNull(
                byTime[t]?.let { d.onProximity(t, it) },
                d.tick(t),
            ).filter { it != WaveDetector.Event.NONE }
        }
    }

    @Test
    fun singleWave() = assertEquals(listOf(WaveDetector.Event.WAVE), wave(100L to true, 350L to false))

    @Test
    fun doubleWave() = assertEquals(
        listOf(WaveDetector.Event.WAVE_TWICE),
        wave(100L to true, 350L to false, 600L to true, 850L to false),
    )

    @Test
    fun coverAndHold() = assertEquals(listOf(WaveDetector.Event.COVER_HOLD), wave(100L to true, 1800L to false))

    @Test
    fun pocketIsNotAGesture() =
        assertEquals(emptyList<WaveDetector.Event>(), wave(100L to true, 9000L to false, until = 10000))

    // ---- brightness curve -------------------------------------------------------------------

    @Test
    fun brightnessCurveRoundTrips() {
        listOf(0f, 0.01f, 0.1f, 0.3f, 0.5f, 0.8f, 1f).forEach { l ->
            assertEquals(l, BrightnessCurve.gammaToLinear(BrightnessCurve.linearToGamma(l)), 0.002f)
        }
        // Halfway on the slider is far below half the light, like Android's own slider.
        assertTrue(BrightnessCurve.gammaToLinear(0.5f) < 0.1f)
    }

    // ---- put away in a pocket -------------------------------------------------------

    /** Gravity (y, z) with the phone tilted back [deg] from upright (0 = upright, 180 = upside down). */
    private fun tilted(deg: Double): Pair<Float, Float> =
        Math.toRadians(deg).let { (9.81 * cos(it)).toFloat() to (9.81 * sin(it)).toFloat() }

    /** Feeds 20 Hz accelerometer samples from [from] to [until], pose from [pose]. */
    private fun PocketDetector.feed(from: Long, until: Long, pose: (Long) -> Pair<Float, Float>) {
        for (t in from..until step 50) {
            val (y, z) = pose(t)
            accel(t, 0f, y, z)
        }
    }

    @Test
    fun thumbOverTheSensorWhileReadingDoesNotLock() {
        val d = PocketDetector().apply { delayMs = 2000 }
        d.feed(0, 8000) { tilted(40.0) }
        d.proximity(5000, near = true)
        assertEquals(false, d.shouldLock(7000))
        assertEquals(false, d.shouldLock(8000))
    }

    @Test
    fun puttingInAPocketLocks() {
        val d = PocketDetector().apply { delayMs = 2000 }
        // Reading, then turned upside down and slid in over half a second.
        d.feed(0, 7000) { t ->
            when {
                t < 4000 -> tilted(40.0)
                t < 4500 -> tilted(40.0 + 140.0 * (t - 4000) / 500)
                else -> tilted(180.0)
            }
        }
        d.proximity(4400, near = true)
        assertEquals(false, d.shouldLock(6000)) // not yet
        assertTrue(d.shouldLock(6400))
    }

    @Test
    fun usingTheScreenWhileCoveredDoesNotLock() {
        val d = PocketDetector().apply { delayMs = 2000 }
        d.feed(0, 7000) { t -> if (t < 4000) tilted(40.0) else tilted(180.0) }
        d.proximity(4400, near = true)
        d.onUse(5000)
        assertEquals(false, d.shouldLock(6400))
    }

    @Test
    fun uncoveringStartsOver() {
        val d = PocketDetector().apply { delayMs = 2000 }
        d.feed(0, 7000) { t -> if (t < 4000) tilted(40.0) else tilted(180.0) }
        d.proximity(4100, near = true)
        d.proximity(5000, near = false)
        assertEquals(false, d.shouldLock(6400))
    }

    @Test
    fun withoutTheAccelerometerOnlyScreenUseCounts() {
        val d = PocketDetector().apply { delayMs = 2000 }
        d.proximity(1000, near = true)
        assertTrue(d.shouldLock(3000))
        d.onUse(3500)
        assertEquals(false, d.shouldLock(4000))
    }
}
