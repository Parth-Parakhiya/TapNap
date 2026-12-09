package com.gestura.app

import com.gestura.app.MotionHub.Gesture
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.zip.GZIPInputStream

/**
 * Replays real sensor recordings from a phone held in the hand through
 * [MotionProcessor] with every motion gesture on, as on the phone. Each recording
 * is one session of a gesture done several times, plus a minute of everyday
 * handling (picking up, putting down on a table). Times are seconds
 * from the start of the recording; each gesture must be reported within
 * [EARLY] before to [LATE] after the moment it was started.
 *
 * Files: test resources `traces/NAME.csv.gz`, lines `type,ms,x,y,z` with type 1 for
 * the accelerometer (m/s², about 400 Hz) and 4 for the gyroscope (rad/s, 100 Hz).
 */
class RecordedTracesTest {

    private class Expect(val gesture: Gesture, val at: List<Double>, val atLeast: Int = at.size)

    private val chops = listOf(433.4, 436.4, 443.4, 447.6, 450.8, 454.0, 456.4, 461.6, 464.7, 466.1)
    private val twists = listOf(24.8, 26.8, 41.8, 45.5, 48.9, 53.6)
    private val knockPairs =
        listOf(17.2, 18.6, 21.2, 24.4, 33.4, 34.9, 37.0, 39.6, 41.9, 43.3, 45.5, 47.8, 49.3)
    private val shakes = listOf(18.0, 20.5, 23.4, 27.1, 31.4, 34.9)

    // The user also chopped during some sessions; those must be (and are only) chops.
    private val chopsInTwist = listOf(36.7, 56.9, 59.3)
    private val chopsInBackTap = listOf(51.9, 53.0)
    private val chopsInEveryday = listOf(34.0, 35.8, 49.8)

    private fun replay(name: String, sensitivity: Int): List<Pair<Double, Gesture>> {
        val p = MotionProcessor().apply {
            enabled = MotionProcessor.Enabled(chop = true, twist = true, backTap = true, shake = true, flip = true)
            chop.threshold = ChopDetector.thresholdFor(sensitivity)
            twist.threshold = TwistDetector.thresholdFor(sensitivity)
            chop.twistRate = twist.threshold // as MotionHub sets them
            shake.twistRate = twist.threshold
            backTap.threshold = BackTapDetector.thresholdFor(sensitivity)
            shake.threshold = ShakeDetector.thresholdFor(sensitivity)
        }
        val hits = mutableListOf<Pair<Double, Gesture>>()
        val stream = javaClass.classLoader!!.getResourceAsStream("traces/$name.csv.gz")
            ?: error("missing trace $name")
        GZIPInputStream(stream).bufferedReader().useLines { lines ->
            for (line in lines) {
                if (line.startsWith("#")) continue
                val f = line.split(',')
                val t = f[1].toLong()
                val x = f[2].toFloat(); val y = f[3].toFloat(); val z = f[4].toFloat()
                val emit: (Gesture) -> Unit = { hits += t / 1000.0 to it }
                if (f[0] == "1") p.accel(t, x, y, z, emit) else p.gyro(t, x, y, z, emit)
            }
        }
        return hits
    }

    private fun near(hit: Pair<Double, Gesture>, e: Expect) =
        hit.second == e.gesture && e.at.any { hit.first in it - EARLY..it + LATE }

    /**
     * Every expected gesture is found (at least [Expect.atLeast] of them), and any
     * other report is one of [tolerated], at most as many times as given.
     */
    private fun check(
        name: String,
        expects: List<Expect>,
        tolerated: Map<Gesture, Int> = emptyMap(),
        sensitivity: Int = GesturePrefs.DEFAULT_SENS,
    ) {
        val hits = replay(name, sensitivity)
        val shown = hits.joinToString { "%.1fs %s".format(it.first, it.second) }
        for (e in expects) {
            val found = e.at.count { s -> hits.any { it.second == e.gesture && it.first in s - EARLY..s + LATE } }
            assertTrue("$name @$sensitivity: ${e.gesture} found $found of ${e.at.size}, want ${e.atLeast}; got $shown",
                found >= e.atLeast)
        }
        val extra = hits.filterNot { h -> expects.any { near(h, it) } }.groupingBy { it.second }.eachCount()
        for ((g, n) in extra) {
            assertTrue("$name @$sensitivity: unexpected $g ×$n; got $shown", n <= (tolerated[g] ?: 0))
        }
    }

    @Test
    fun chopChop() = check("chop", listOf(Expect(Gesture.CHOP, chops)))

    @Test
    fun twistTwice() = check(
        "twist",
        listOf(Expect(Gesture.TWIST, twists), Expect(Gesture.CHOP, chopsInTwist)),
    )

    @Test
    fun backTapTwice() = check(
        "backtap",
        // Back-to-back chops 1.1 s apart may count once.
        listOf(Expect(Gesture.BACK_TAP_2, knockPairs, atLeast = 12), Expect(Gesture.CHOP, chopsInBackTap, atLeast = 1)),
    )

    @Test
    fun shake() = check("shake", listOf(Expect(Gesture.SHAKE, shakes)))

    @Test
    fun everydayHandling() = check(
        "everyday",
        listOf(Expect(Gesture.CHOP, chopsInEveryday)),
        // Two light knocks at 30.3 s; likely taps on the screen, which the app ignores
        // through touch events that the recording doesn't have.
        tolerated = mapOf(Gesture.BACK_TAP_2 to 1),
    )

    @Test
    fun holdsUpAcrossSensitivities() {
        for (s in listOf(20, 35, 65, 80)) {
            check("chop", listOf(Expect(Gesture.CHOP, chops)), sensitivity = s)
            check("shake", listOf(Expect(Gesture.SHAKE, shakes)), sensitivity = s)
            check("twist", listOf(Expect(Gesture.TWIST, twists), Expect(Gesture.CHOP, chopsInTwist, atLeast = 2)),
                sensitivity = s)
            check("backtap", listOf(Expect(Gesture.BACK_TAP_2, knockPairs, atLeast = 12)),
                tolerated = mapOf(Gesture.CHOP to 2, Gesture.SHAKE to 1), sensitivity = s)
        }
    }

    private companion object {
        const val EARLY = 0.5
        const val LATE = 2.0
    }
}
