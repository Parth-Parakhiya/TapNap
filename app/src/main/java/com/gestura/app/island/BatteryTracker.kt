package com.gestura.app.island

sealed interface BatteryEvent {
    data class Plugged(val level: Int) : BatteryEvent
    data object Unplugged : BatteryEvent
    data class Low(val level: Int) : BatteryEvent
}

/**
 * Turns battery readings into moments worth showing. The first reading after construction or
 * [reset] is the sticky broadcast (what the battery already was), so it says nothing. A low
 * warning fires once per threshold on the way down, and again only after the level has been
 * back above it.
 */
class BatteryTracker {

    private var last: Pair<Int, Boolean>? = null
    private val armed = mutableSetOf<Int>()

    fun reset() {
        last = null
    }

    @Suppress("UNUSED_PARAMETER")
    fun update(level: Int, plugged: Boolean, now: Long): List<BatteryEvent> {
        val before = last
        last = level to plugged
        LOW.forEach { if (level > it) armed += it }
        if (before == null) {
            LOW.forEach { if (level <= it) armed -= it }
            return emptyList()
        }
        val events = mutableListOf<BatteryEvent>()
        if (plugged && !before.second) events += BatteryEvent.Plugged(level)
        if (!plugged && before.second) events += BatteryEvent.Unplugged
        val crossed = LOW.filter { level <= it && it in armed }
        if (crossed.isNotEmpty()) {
            armed -= crossed.toSet()
            if (!plugged) events += BatteryEvent.Low(level)
        }
        return events
    }

    private companion object {
        val LOW = listOf(20, 10, 5)
    }
}
