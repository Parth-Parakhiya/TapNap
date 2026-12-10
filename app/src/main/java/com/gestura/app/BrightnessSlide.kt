package com.gestura.app

import android.content.Context
import android.provider.Settings
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.BrightnessMedium
import kotlin.math.roundToInt

/**
 * Slide along the status bar to change brightness (LineageOS, older Samsung
 * and Xiaomi phones). Uses Android's perceptual brightness curve so the slide
 * feels even, and shows the level in a pop-up like the system slider.
 */
class BrightnessSlide(private val context: Context, private val hud: () -> Hud?) {

    private var startGamma = 0f
    private var active = false
    private var lastWritten = -1

    /** Starts a slide. Returns false (and says why) if brightness can't be changed now. */
    fun begin(): Boolean {
        active = false
        val resolver = context.contentResolver
        if (!Settings.System.canWrite(context)) {
            hud()?.show(Icons.Rounded.BrightnessMedium, context.getString(R.string.hud_needs_access))
            return false
        }
        val auto = Settings.System.getInt(
            resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
        ) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        if (auto) {
            if (!GesturePrefs.on(context, GesturePrefs.BRIGHTNESS_ADAPTIVE_OFF)) {
                hud()?.show(Icons.Rounded.BrightnessAuto, context.getString(R.string.hud_adaptive_on), key = "brightness")
                return false
            }
            Settings.System.putInt(
                resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
            )
            hud()?.show(Icons.Rounded.BrightnessAuto, context.getString(R.string.hud_adaptive_off), key = "brightness")
        }
        val current = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        startGamma = BrightnessCurve.linearToGamma((current - MIN) / (MAX - MIN).toFloat())
        lastWritten = current
        active = true
        return true
    }

    /** @param fractionOfWidth finger movement since the start, as a fraction of the screen width */
    fun update(fractionOfWidth: Float) {
        if (!active) return
        val speed = GesturePrefs.int(context, GesturePrefs.BRIGHTNESS_SPEED) / 100f
        val gamma = (startGamma + fractionOfWidth * speed).coerceIn(0f, 1f)
        val value = (MIN + BrightnessCurve.gammaToLinear(gamma) * (MAX - MIN)).roundToInt().coerceIn(MIN, MAX)
        if (value != lastWritten) {
            runCatching { Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value) }
            lastWritten = value
        }
        hud()?.show(
            Icons.Rounded.BrightnessMedium,
            context.getString(R.string.hud_brightness, (gamma * 100).roundToInt()),
            progress = gamma,
            durationMs = 1200,
            key = "brightness",
        )
    }

    fun end() {
        active = false
    }

    private companion object {
        const val MIN = 1
        const val MAX = 255
    }
}
