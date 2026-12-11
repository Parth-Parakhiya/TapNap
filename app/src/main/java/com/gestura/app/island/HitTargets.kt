package com.gestura.app.island

/**
 * The buttons and seek bars on an expanded card, in screen pixels. The card is drawn in a window
 * that never takes touches, so the island's touch window asks this registry what is under the
 * finger before treating a touch as an island gesture. Main thread only.
 */
class HitTargets {

    sealed interface Target {
        val id: String
        val box: Box
    }

    class Button(override val id: String, override val box: Box, val run: () -> Unit) : Target

    /** [live]: [onSeek] runs while dragging too, not only when the finger lifts. */
    class Seek(override val id: String, override val box: Box, val live: Boolean = false, val onSeek: (Float) -> Unit) : Target

    /** An area whose touches go to a view drawn there (the island's widget), whole gestures at a time. */
    class Forward(override val id: String, override val box: Box, val onEvent: (android.view.MotionEvent) -> Unit) : Target

    private val targets = LinkedHashMap<String, Target>()

    fun set(target: Target) {
        targets.remove(target.id)
        targets[target.id] = target
    }

    fun remove(id: String) {
        targets.remove(id)
    }

    fun clear() = targets.clear()

    /** The target under (x, y), the most recently registered winning; [slop] grows every target. */
    fun hit(x: Float, y: Float, slop: Int = 0): Target? = targets.values.lastOrNull { t ->
        val b = t.box
        x >= b.left - slop && x < b.right + slop && y >= b.top - slop && y < b.bottom + slop
    }
}

/** Where along a seek bar the finger is, 0..1. */
fun seekFraction(x: Float, box: Box): Float =
    if (box.width <= 0) 0f else ((x - box.left) / box.width).coerceIn(0f, 1f)
