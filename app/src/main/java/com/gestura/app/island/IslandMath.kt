package com.gestura.app.island

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The colour that best represents an image (album art) for tinting a card: pixels are grouped
 * into coarse colour buckets, each bucket is scored by its pixel count weighted towards vivid
 * colours, and the winner's average is returned. Transparent pixels don't count.
 */
fun dominantColorOrNull(pixels: IntArray): Int? {
    val count = HashMap<Int, IntArray>() // bucket -> [n, r, g, b]
    for (p in pixels) {
        if ((p ushr 24) < 128) continue
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        val bucket = ((r shr 5) shl 6) or ((g shr 5) shl 3) or (b shr 5)
        val s = count.getOrPut(bucket) { IntArray(4) }
        s[0]++; s[1] += r; s[2] += g; s[3] += b
    }
    if (count.isEmpty()) return null
    val best = count.values.maxBy { s ->
        val r = s[1] / s[0]; val g = s[2] / s[0]; val b = s[3] / s[0]
        val hi = max(r, max(g, b)); val lo = min(r, min(g, b))
        val saturation = if (hi == 0) 0f else (hi - lo).toFloat() / hi
        s[0] * (1f + 3f * saturation)
    }
    val n = best[0]
    return (0xFF shl 24) or ((best[1] / n) shl 16) or ((best[2] / n) shl 8) or (best[3] / n)
}

fun dominantColor(pixels: IntArray): Int = dominantColorOrNull(pixels) ?: 0xFF000000.toInt()

/** Where playback is now, from a PlaybackState snapshot, clamped to the track. */
fun mediaPosition(position: Long, speed: Float, updateTime: Long, now: Long, duration: Long, playing: Boolean): Long {
    val p = if (playing) position + ((now - updateTime) * speed).toLong() else position
    return if (duration > 0) p.coerceIn(0, duration) else max(0, p)
}

/**
 * Charging power from BatteryManager's current (µA on most phones, mA on some) and voltage (mV).
 * Below 20 000 in magnitude the value can't sensibly be µA (that would be under 20 mA), so it's mA.
 */
fun chargingWatts(current: Int, millivolts: Int): Double {
    val a = abs(current.toLong())
    val amps = if (a < 20_000) a / 1_000.0 else a / 1_000_000.0
    return amps * millivolts / 1_000.0
}

/** "0:33", "12:05", "1:00:01". */
fun formatClock(ms: Long): String {
    val total = max(0, ms) / 1000
    val h = total / 3600
    val m = (total / 60) % 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** What to call a USB device: its product name, else its maker; null means "a USB device". */
fun usbName(product: String?, manufacturer: String?): String? =
    product?.trim()?.takeIf { it.isNotEmpty() } ?: manufacturer?.trim()?.takeIf { it.isNotEmpty() }
