package com.gestura.app

import com.gestura.app.MotionHub.Gesture
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import java.util.Random

/**
 * End-to-end motion checks: simulated hand movements, with gravity, rotation and
 * sensor noise, sampled at the rates the app asks for and run through
 * [MotionProcessor] with every motion gesture on at default sensitivity, exactly
 * as on the phone. Each gesture must fire once, and everyday handling must fire
 * nothing.
 *
 * Simulation: the phone's tilt back from upright is [Pose.pitch] (rotation about
 * its short x axis) and its twist is [Pose.roll] (about its long y axis). Upright,
 * the accelerometer reads +9.81 on y; flat face up, +9.81 on z.
 */
class MotionRealisticTest {

    /** Orientation (radians) and the hand's own acceleration in the phone's frame (m/s²). */
    private class Pose(
        val pitch: Double,
        val roll: Double = 0.0,
        val lx: Double = 0.0,
        val ly: Double = 0.0,
        val lz: Double = 0.0,
    )

    private data class Run(val gestures: List<Gesture>)

    /** Holding the phone to look at it: tilted back about 35°. */
    private val viewing = Math.toRadians(35.0)

    private fun simulate(
        untilMs: Long,
        accelStepMs: Double = 10.0,
        backTap: Boolean = false,
        touches: List<Long> = emptyList(),
        seed: Long = 1,
        pose: (Double) -> Pose,
    ): Run {
        val rnd = Random(seed)
        val p = MotionProcessor().apply {
            enabled = MotionProcessor.Enabled(
                chop = true, twist = true, backTap = backTap, shake = true, flip = true,
            )
            chop.threshold = ChopDetector.thresholdFor(GesturePrefs.DEFAULT_SENS)
            twist.threshold = TwistDetector.thresholdFor(GesturePrefs.DEFAULT_SENS)
            chop.twistRate = twist.threshold // as MotionHub sets them
            shake.twistRate = twist.threshold
            this.backTap.threshold = BackTapDetector.thresholdFor(GesturePrefs.DEFAULT_SENS)
            shake.threshold = ShakeDetector.thresholdFor(GesturePrefs.DEFAULT_SENS)
        }
        val out = mutableListOf<Gesture>()
        val emit: (Gesture) -> Unit = { out += it }
        val h = 0.5 // ms, for rates of turn
        var nextAccel = 0.0
        var nextGyro = 0.0
        var touch = 0
        var t = 0.0
        while (t <= untilMs) {
            while (touch < touches.size && touches[touch] <= t) p.backTap.onTouch(touches[touch++])
            if (t >= nextAccel) {
                val s = pose(t)
                val g = 9.81
                // Gravity in the phone's frame after tilting back by pitch, then twisting by roll.
                val gx = g * sin(s.pitch) * sin(s.roll)
                val gy = g * cos(s.pitch)
                val gz = g * sin(s.pitch) * cos(s.roll)
                val n = 0.12
                p.accel(
                    t.toLong(),
                    (gx + s.lx + rnd.nextGaussian() * n).toFloat(),
                    (gy + s.ly + rnd.nextGaussian() * n).toFloat(),
                    (gz + s.lz + rnd.nextGaussian() * n).toFloat(),
                    emit,
                )
                nextAccel += accelStepMs
            }
            if (t >= nextGyro) {
                val a = pose(t - h)
                val b = pose(t + h)
                val n = 0.03
                p.gyro(
                    t.toLong(),
                    ((b.pitch - a.pitch) / (2 * h) * 1000 + rnd.nextGaussian() * n).toFloat(),
                    ((b.roll - a.roll) / (2 * h) * 1000 + rnd.nextGaussian() * n).toFloat(),
                    (rnd.nextGaussian() * n).toFloat(),
                    emit,
                )
                nextGyro += 10.0
            }
            t += 1.0
        }
        return Run(out)
    }

    // ---- movement building blocks -------------------------------------------------------

    /** 0 → 1 → 0 over [dur] ms starting at [start]: a smooth bump. */
    private fun bump(t: Double, start: Double, dur: Double): Double {
        val u = (t - start) / dur
        return if (u in 0.0..1.0) (1 - cos(2 * PI * u)) / 2 else 0.0
    }

    /** One full sine cycle over [dur] ms starting at [start]. */
    private fun cycle(t: Double, start: Double, dur: Double): Double {
        val u = (t - start) / dur
        return if (u in 0.0..1.0) sin(2 * PI * u) else 0.0
    }

    /**
     * A chop: the forearm swings the phone down along its long axis and back, so it
     * both accelerates hard along y and tips forward by [swing] radians, with a little
     * wrist roll.
     */
    private fun chopPose(t: Double, starts: List<Double>, dur: Double, peak: Double, swing: Double): Pose {
        var ly = 0.0
        var pitch = viewing
        var roll = 0.0
        for (s in starts) {
            ly += -peak * cycle(t, s, dur)
            pitch -= swing * bump(t, s, dur)
            roll += 0.12 * cycle(t, s, dur)
        }
        return Pose(pitch, roll, ly = ly)
    }

    private fun fired(run: Run, g: Gesture) = run.gestures.count { it == g }

    // ---- gestures that must fire --------------------------------------------------------

    @Test
    fun chopChop() {
        for ((peak, dur, gap) in listOf(
            Triple(22.0, 220.0, 380.0), // moderate
            Triple(30.0, 200.0, 350.0), // firm
            Triple(38.0, 170.0, 300.0), // hard and quick
            Triple(26.0, 260.0, 450.0), // slower
        )) {
            for (swing in listOf(0.3, 0.6)) {
                val run = simulate(2500) { t -> chopPose(t, listOf(400.0, 400.0 + gap), dur, peak, swing) }
                assertEquals("chop peak=$peak dur=$dur gap=$gap swing=$swing: $run", listOf(Gesture.CHOP), run.gestures)
            }
        }
    }

    @Test
    fun twistTwice() {
        for ((amplitude, period) in listOf(0.8 to 450.0, 1.1 to 500.0, 0.7 to 380.0)) {
            val run = simulate(2500) { t ->
                val u = t - 400
                Pose(viewing, roll = if (u in 0.0..2 * period) amplitude * sin(2 * PI * u / period) else 0.0)
            }
            assertEquals("twist a=$amplitude p=$period: $run", listOf(Gesture.TWIST), run.gestures)
        }
    }

    @Test
    fun shake() {
        val run = simulate(2500) { t ->
            val on = t in 300.0..1300.0
            Pose(viewing + if (on) 0.15 * sin(2 * PI * t / 220) else 0.0, lx = if (on) 24 * sin(2 * PI * t / 220) else 0.0)
        }
        assertEquals("$run", listOf(Gesture.SHAKE), run.gestures)
    }

    /** A knock on the back: a few ms of push into the phone, then a little ringing. */
    private fun knock(t: Double, at: List<Double>, peak: Double = 9.0): Double =
        at.sumOf { k -> val u = t - k; if (u in 0.0..14.0) peak * sin(PI * u / 5) * Math.exp(-u / 4) else 0.0 }

    @Test
    fun backTapTwice() {
        val run = simulate(2000, accelStepMs = 2.5, backTap = true) { t ->
            Pose(viewing + 0.01 * sin(2 * PI * t / 125), lz = knock(t, listOf(600.0, 840.0), peak = 14.0))
        }
        assertEquals("$run", listOf(Gesture.BACK_TAP_2), run.gestures)
    }

    @Test
    fun flipFaceDown() {
        val flat = PI / 2
        val run = simulate(5000, accelStepMs = 50.0) { t ->
            val turn = ((t - 500) / 700).coerceIn(0.0, 1.0)
            Pose(flat, roll = PI * (1 - cos(PI * turn)) / 2)
        }
        assertEquals("$run", listOf(Gesture.FLIP_DOWN), run.gestures)
    }

    // ---- everyday handling that must fire nothing --------------------------------------

    private fun assertNothing(name: String, run: Run) = assertEquals("$name: $run", emptyList<Gesture>(), run.gestures)

    @Test
    fun walkingWhileReading() = assertNothing("walking", simulate(10_000) { t ->
        val step = 2 * PI * t / 540
        Pose(viewing + 0.06 * sin(step / 2), roll = 0.05 * sin(step / 2), ly = 3.0 * sin(step), lx = 1.2 * sin(step / 2))
    })

    @Test
    fun armSwingingWhileWalking() = assertNothing("arm swing", simulate(10_000) { t ->
        // Phone in a hanging hand, swinging like a pendulum about 40° each way.
        val a = 0.7 * sin(2 * PI * t / 1100)
        Pose(PI + a, lz = 4.0 * cos(2 * PI * t / 1100), ly = 2.0 * sin(4 * PI * t / 1100))
    })

    @Test
    fun runningWithPhoneInHand() = assertNothing("running", simulate(10_000) { t ->
        val step = 2 * PI * t / 360
        Pose(viewing + 0.15 * sin(step / 2), roll = 0.1 * sin(step / 2), ly = 9.0 * sin(step), lx = 4.0 * sin(step / 2))
    })

    @Test
    fun pickingUpFromTable() = assertNothing("pick up", simulate(3000) { t ->
        val u = ((t - 500) / 700).coerceIn(0.0, 1.0)
        Pose(PI / 2 - (PI / 2 - viewing) * (1 - cos(PI * u)) / 2, ly = 7.0 * cycle(t, 500.0, 700.0))
    })

    @Test
    fun puttingDownOnTable() = assertNothing("put down", simulate(3000) { t ->
        val u = ((t - 500) / 700).coerceIn(0.0, 1.0)
        val landing = bump(t, 1200.0, 30.0) * 14
        Pose(viewing + (PI / 2 - viewing) * (1 - cos(PI * u)) / 2, ly = -7.0 * cycle(t, 500.0, 700.0), lz = landing)
    })

    @Test
    fun raisingToLook() = assertNothing("raise", simulate(3000) { t ->
        Pose(PI - (PI - viewing) * ((t - 500) / 450).coerceIn(0.0, 1.0), ly = 12.0 * cycle(t, 500.0, 450.0))
    })

    @Test
    fun typing() {
        val taps = (0 until 40).map { 300L + it * 190L + (it % 3) * 37L }
        assertNothing("typing", simulate(8500, accelStepMs = 2.5, backTap = true, touches = taps) { t ->
            Pose(viewing, lz = -knock(t, taps.map { it.toDouble() + 3 }, peak = 4.0))
        })
    }

    @Test
    fun phoneInPocketWhileWalking() = assertNothing("pocket walk", simulate(10_000) { t ->
        val step = 2 * PI * t / 540
        val heel = (0 until 20).sumOf { bump(t, 270.0 * it * 2 + 100, 45.0) } * 8
        Pose(PI - 0.2 + 0.25 * sin(step / 2), ly = 4.0 * sin(step) + heel, lz = 2.0 * sin(step / 2))
    })

    @Test
    fun plonkingOntoSofa() = assertNothing("sit down", simulate(3000) { t ->
        Pose(viewing, ly = -18 * bump(t, 800.0, 70.0) + 6 * bump(t, 870.0, 120.0))
    })
}
