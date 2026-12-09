package com.gestura.app

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.io.BufferedWriter
import java.io.File

/**
 * Runs the motion and proximity detectors. Only the sensors that the enabled
 * gestures need are on, at the lowest rate that works:
 *  - screen on: accelerometer (fast only for back tap), gyroscope for twist,
 *    proximity for waves and pocket lock;
 *  - screen off: only for gestures the user allowed with the screen off, using
 *    "wake-up" sensors with batching so the phone isn't kept awake needlessly.
 *    Flip to silence samples a few times a second.
 *
 * Sensor callbacks run on their own thread; results are posted to the main thread.
 */
class MotionHub(
    private val context: Context,
    private val listener: (Gesture) -> Unit,
) : SensorEventListener {

    enum class Gesture(val feature: Feature) {
        CHOP(Feature.CHOP),
        TWIST(Feature.TWIST),
        BACK_TAP_2(Feature.BACK_TAP),
        BACK_TAP_3(Feature.BACK_TAP),
        SHAKE(Feature.SHAKE),
        FLIP_DOWN(Feature.FLIP),
        FLIP_UP(Feature.FLIP),
        PUT_AWAY(Feature.PUT_AWAY),
        WAVE(Feature.WAVE),
        WAVE_TWICE(Feature.WAVE),
        COVER_HOLD(Feature.WAVE),
    }

    private val sensors = context.getSystemService(SensorManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val accel: Sensor? = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val accelWake: Sensor? = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER, true)
    private val gyro: Sensor? = sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val gyroWake: Sensor? = sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE, true)
    private val proximity: Sensor? = sensors.getDefaultSensor(Sensor.TYPE_PROXIMITY)

    private val thread = HandlerThread("GesturaSensors").apply { start() }
    private val sensorHandler = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())

    // Detectors (used on the sensor thread).
    private val motion = MotionProcessor()
    private val chop get() = motion.chop
    private val twist get() = motion.twist
    private val backTap get() = motion.backTap
    private val shake get() = motion.shake
    private val flip get() = motion.flip
    private val putAway get() = motion.putAway
    private val wave = WaveDetector()

    /** What's switched on right now, decided on the main thread in [update]. */
    @Volatile private var active = Active()

    private data class Active(
        val chop: Boolean = false,
        val twist: Boolean = false,
        val backTap: Boolean = false,
        val shake: Boolean = false,
        val flip: Boolean = false,
        val putAwayFaceDown: Boolean = false,
        val putAwayPocket: Boolean = false,
        val putAwayDelayMs: Long = 0,
        val wave: Boolean = false,
        val testing: Feature? = null,
        val screenOn: Boolean = false,
    )

    private data class Registration(val sensor: Sensor, val rateUs: Int, val latencyUs: Int)

    private var registered: Set<Registration> = emptySet()
    @Volatile private var near: Boolean? = null
    private var mediaStoppedAt = 0L
    private var recorder: BufferedWriter? = null

    private val playback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
            if (!audio.isMusicActive) mediaStoppedAt = SystemClock.elapsedRealtime()
            lastScreenOn?.let { update(it) }
        }
    }
    private var playbackRegistered = false
    private var lastScreenOn: Boolean? = null
    private val graceOver = Runnable { lastScreenOn?.let { update(it) } }

    val hasGyroscope: Boolean get() = gyro != null
    val hasProximity: Boolean get() = proximity != null

    /** Re-reads the settings and switches sensors on or off. Main thread. */
    fun update(screenOn: Boolean) {
        lastScreenOn = screenOn
        val testing = GestureLab.testing.value
        fun on(f: Feature) = GesturePrefs.on(context, f.onKey) || testing == f
        val a = Active(
            chop = on(Feature.CHOP),
            twist = on(Feature.TWIST) && gyro != null,
            backTap = on(Feature.BACK_TAP),
            shake = on(Feature.SHAKE),
            flip = on(Feature.FLIP),
            putAwayFaceDown = GesturePrefs.on(context, GesturePrefs.PUT_AWAY_ON) &&
                GesturePrefs.on(context, GesturePrefs.PUT_AWAY_FACE_DOWN),
            putAwayPocket = GesturePrefs.on(context, GesturePrefs.PUT_AWAY_ON) &&
                GesturePrefs.on(context, GesturePrefs.PUT_AWAY_POCKET),
            putAwayDelayMs = GesturePrefs.int(context, GesturePrefs.PUT_AWAY_DELAY_MS).toLong(),
            wave = on(Feature.WAVE) && proximity != null,
            testing = testing,
            screenOn = screenOn,
        )
        if (a.wave != playbackRegistered) {
            if (a.wave) audio.registerAudioPlaybackCallback(playback, main) else audio.unregisterAudioPlaybackCallback(playback)
            playbackRegistered = a.wave
        }
        applyThresholds(a)
        active = a
        motion.enabled = MotionProcessor.Enabled(
            chop = a.chop,
            twist = a.twist,
            backTap = a.backTap && a.screenOn,
            shake = a.shake,
            flip = a.flip,
            putAwayFaceDown = a.putAwayFaceDown && a.screenOn && a.testing == null,
            putAwayPocket = a.putAwayPocket && a.screenOn,
        )
        register(wanted(a))
    }

    private fun applyThresholds(a: Active) {
        chop.threshold = ChopDetector.thresholdFor(GesturePrefs.int(context, GesturePrefs.CHOP_SENS))
        twist.threshold = TwistDetector.thresholdFor(GesturePrefs.int(context, GesturePrefs.TWIST_SENS))
        // Gyro samples only arrive with twist on; then a twist mustn't also count as a chop or shake.
        chop.twistRate = twist.threshold
        shake.twistRate = twist.threshold
        backTap.threshold = BackTapDetector.thresholdFor(GesturePrefs.int(context, GesturePrefs.BACK_TAP_SENS))
        backTap.maxTaps = if (a.testing == Feature.BACK_TAP ||
            !GesturePrefs.action(context, GesturePrefs.BACK_TAP_TRIPLE).isNone
        ) 3 else 2
        shake.threshold = ShakeDetector.thresholdFor(GesturePrefs.int(context, GesturePrefs.SHAKE_SENS))
        flip.holdMs = GesturePrefs.int(context, GesturePrefs.FLIP_HOLD_MS).toLong()
        putAway.holdMs = a.putAwayDelayMs
        motion.pocket.delayMs = a.putAwayDelayMs
        wave.doubleEnabled = a.testing == Feature.WAVE ||
            !GesturePrefs.action(context, GesturePrefs.WAVE_TWICE).isNone
    }

    private fun waveListening(a: Active): Boolean {
        if (!a.wave) return false
        if (a.testing == Feature.WAVE) return true
        if (!GesturePrefs.on(context, GesturePrefs.WAVE_MEDIA_ONLY)) return a.screenOn
        if (audio.isMusicActive) return true
        // Keep listening a while after pausing, so a wave can resume playback.
        val left = MEDIA_GRACE_MS - (SystemClock.elapsedRealtime() - mediaStoppedAt)
        if (mediaStoppedAt > 0 && left > 0) {
            main.removeCallbacks(graceOver)
            main.postDelayed(graceOver, left + 100)
            return true
        }
        return false
    }

    private fun wanted(a: Active): Set<Registration> {
        val out = mutableSetOf<Registration>()
        if (BuildConfig.DEBUG && Prefs.of(context).getBoolean(DEBUG_RECORD, false)) {
            accel?.let { out += Registration(it, SensorManager.SENSOR_DELAY_FASTEST, 0) }
            gyro?.let { out += Registration(it, SensorManager.SENSOR_DELAY_FASTEST, 0) }
            startRecording()
            return out
        }
        stopRecording()
        val testingMotion = a.testing != null && a.screenOn
        if (a.screenOn) {
            val accelRate = when {
                a.backTap -> BACK_TAP_RATE_US
                a.chop || a.shake -> MOTION_RATE_US
                a.flip || a.putAwayFaceDown || a.putAwayPocket -> SLOW_RATE_US
                else -> null
            }
            if (accelRate != null) accel?.let { out += Registration(it, accelRate, 0) }
            if (a.twist) gyro?.let { out += Registration(it, MOTION_RATE_US, 0) }
            if (waveListening(a) || a.putAwayPocket) proximity?.let { out += Registration(it, SensorManager.SENSOR_DELAY_NORMAL, 0) }
        } else if (!testingMotion) {
            val chopOff = a.chop && GesturePrefs.on(context, GesturePrefs.CHOP_SCREEN_OFF)
            val twistOff = a.twist && GesturePrefs.on(context, GesturePrefs.TWIST_SCREEN_OFF)
            accelWake?.let {
                when {
                    chopOff -> out += Registration(it, SCREEN_OFF_RATE_US, SCREEN_OFF_LATENCY_US)
                    a.flip -> out += Registration(it, SLOW_RATE_US * 4, FLIP_LATENCY_US)
                }
            }
            if (twistOff) gyroWake?.let { out += Registration(it, SCREEN_OFF_RATE_US, SCREEN_OFF_LATENCY_US) }
            if (waveListening(a)) proximity?.let { out += Registration(it, SensorManager.SENSOR_DELAY_NORMAL, 0) }
        }
        return out
    }

    private fun register(want: Set<Registration>) {
        if (want == registered) return
        sensors.unregisterListener(this)
        near = null
        sensorHandler.post { resetDetectors() }
        want.forEach { r ->
            sensors.registerListener(this, r.sensor, r.rateUs, r.latencyUs, sensorHandler)
        }
        registered = want
        log { "sensors: ${want.joinToString { "${it.sensor.stringType.substringAfterLast('.')}@${it.rateUs}us" }}" }
    }

    private fun resetDetectors() {
        motion.reset()
        wave.reset()
    }

    /** A finger touched the screen (back taps must not be confused with screen taps). */
    fun onTouch() {
        val t = SystemClock.elapsedRealtime()
        sensorHandler.post {
            backTap.onTouch(t)
            motion.pocket.onUse(t)
        }
    }

    /**
     * Was the phone swung around (a chop, a shake) in the last [ms]? Taps made
     * while it moves like that are fingers gripping it, not a double tap. Only
     * known while the accelerometer runs (a movement gesture is on).
     */
    fun swungWithin(ms: Long): Boolean {
        val last = motion.lastSwing
        return last != Long.MIN_VALUE && SystemClock.elapsedRealtime() - last <= ms
    }

    /** Something on screen was clicked, scrolled or opened: the phone is in use, not in a pocket. */
    fun onUiActivity() {
        val t = SystemClock.elapsedRealtime()
        sensorHandler.post { motion.pocket.onUse(t) }
    }

    /**
     * Is the proximity sensor covered (pocket, bag)? Uses the live reading if
     * the sensor is on; otherwise switches it on just long enough to ask.
     */
    fun checkCovered(callback: (Boolean) -> Unit) {
        near?.let { return callback(it) }
        val p = proximity ?: return callback(false)
        var done = false
        val once = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (done) return
                done = true
                sensors.unregisterListener(this)
                val covered = event.values[0] < p.maximumRange
                main.post { callback(covered) }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sensors.registerListener(once, p, SensorManager.SENSOR_DELAY_FASTEST, sensorHandler)
        main.postDelayed({
            if (!done) {
                done = true
                sensors.unregisterListener(once)
                callback(false)
            }
        }, POCKET_CHECK_TIMEOUT_MS)
    }

    // ---- sensor thread ---------------------------------------------------------------

    override fun onSensorChanged(event: SensorEvent) {
        val t = event.timestamp / 1_000_000
        val v = event.values
        recorder?.let { runCatching { it.write("${event.sensor.type},$t,${v[0]},${v[1]},${v.getOrElse(2) { 0f }}\n") } }
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> onAccel(t, v[0], v[1], v[2])
            Sensor.TYPE_GYROSCOPE -> onGyro(t, v[0], v[1], v[2])
            Sensor.TYPE_PROXIMITY -> onProximity(t, v[0] < event.sensor.maximumRange)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private var reported = FloatArray(4)

    private fun onAccel(t: Long, x: Float, y: Float, z: Float) {
        motion.accel(t, x, y, z, ::fire)
        val a = active
        if (a.testing == null) return
        if (a.chop) strength(a, Feature.CHOP, 0, chop.lastStrength)
        if (a.shake) strength(a, Feature.SHAKE, 1, shake.lastStrength)
        if (a.backTap && a.screenOn) strength(a, Feature.BACK_TAP, 2, backTap.lastStrength)
    }

    private fun onGyro(t: Long, x: Float, y: Float, z: Float) {
        motion.gyro(t, x, y, z, ::fire)
        val a = active
        if (a.twist && a.testing != null) strength(a, Feature.TWIST, 3, twist.lastStrength)
    }

    private val pocketLock = Runnable {
        if (near == true && active.putAwayPocket && active.screenOn &&
            motion.pocket.shouldLock(SystemClock.elapsedRealtime())
        ) fire(Gesture.PUT_AWAY)
    }

    private val waveTick = Runnable {
        if (wave.tick(SystemClock.elapsedRealtime()) == WaveDetector.Event.WAVE) fire(Gesture.WAVE)
    }

    private fun onProximity(t: Long, isNear: Boolean) {
        val a = active
        val first = near == null
        near = isNear
        motion.pocket.proximity(t, isNear)
        if (a.putAwayPocket && a.screenOn) {
            sensorHandler.removeCallbacks(pocketLock)
            if (isNear) sensorHandler.postDelayed(pocketLock, a.putAwayDelayMs)
        }
        // The first reading after switching on is the current state, not a movement.
        if (!a.wave || first) return
        when (wave.onProximity(t, isNear)) {
            WaveDetector.Event.WAVE -> fire(Gesture.WAVE)
            WaveDetector.Event.WAVE_TWICE -> fire(Gesture.WAVE_TWICE)
            WaveDetector.Event.COVER_HOLD -> fire(Gesture.COVER_HOLD)
            WaveDetector.Event.NONE -> Unit
        }
        sensorHandler.removeCallbacks(waveTick)
        if (wave.isWaiting) sensorHandler.postDelayed(waveTick, WaveDetector.SECOND_WAVE_WAIT_MS + 50)
    }

    /** Live tester: report how strong the last movement was, when it changes. */
    private fun strength(a: Active, feature: Feature, slot: Int, value: Float) {
        if (a.testing != feature || value < 0.3f || value == reported[slot]) return
        reported[slot] = value
        main.post { GestureLab.report(feature, hit = false, strength = value) }
    }

    private fun fire(g: Gesture) {
        main.post {
            val testing = GestureLab.testing.value
            if (testing == g.feature) {
                if (g != Gesture.FLIP_UP) GestureLab.report(g.feature, hit = true, strength = 1f)
                return@post
            }
            log { "motion $g" }
            listener(g)
        }
    }

    // ---- debug recording (debug builds only) ----------------------------------------

    private fun startRecording() {
        if (recorder != null) return
        val file = File(context.filesDir, "sensors.csv")
        recorder = runCatching { file.bufferedWriter() }.getOrNull()
        log { "recording sensors to $file" }
    }

    private fun stopRecording() {
        val r = recorder ?: return
        recorder = null
        sensorHandler.post { runCatching { r.close() } }
    }

    fun release() {
        sensors.unregisterListener(this)
        registered = emptySet()
        if (playbackRegistered) audio.unregisterAudioPlaybackCallback(playback)
        playbackRegistered = false
        main.removeCallbacksAndMessages(null)
        stopRecording()
        thread.quitSafely()
    }

    private inline fun log(message: () -> String) {
        if (BuildConfig.DEBUG) Log.d("Gestura", message())
    }

    companion object {
        const val DEBUG_RECORD = "debug_record_sensors"
        private const val BACK_TAP_RATE_US = 2_500        // 400 Hz: knocks are only a few ms long
        private const val MOTION_RATE_US = 10_000         // 100 Hz
        private const val SLOW_RATE_US = 50_000           // 20 Hz
        private const val SCREEN_OFF_RATE_US = 20_000     // 50 Hz
        private const val SCREEN_OFF_LATENCY_US = 100_000 // wake the phone at most 10× a second
        private const val FLIP_LATENCY_US = 1_000_000     // flip needs no hurry: once a second
        private const val MEDIA_GRACE_MS = 5 * 60_000L
        private const val POCKET_CHECK_TIMEOUT_MS = 300L

        fun canRunScreenOff(context: Context): Boolean =
            context.getSystemService(SensorManager::class.java)
                .getDefaultSensor(Sensor.TYPE_ACCELEROMETER, true) != null

        fun hasSensor(context: Context, type: Int): Boolean =
            context.getSystemService(SensorManager::class.java).getDefaultSensor(type) != null
    }
}
