package com.gestura.app.island

/**
 * Decides what the island shows. Pure: callers pass the time in and call [tick]
 * at [nextDeadline]. Rules:
 *  - the highest-priority activity is the main one (newest wins a tie), the next
 *    one shows beside it; [swap] pins the other until either goes away or a new
 *    activity with a higher priority than the pinned one arrives;
 *  - alerts show one at a time, queue behind each other (at most [MAX_QUEUED]
 *    waiting, oldest dropped), and an alert with the same key as one showing or
 *    waiting replaces it where it is;
 *  - alerts wait while the island is expanded; expanding puts a showing alert
 *    back at the front of the line;
 *  - expanded needs an activity, and collapses [expandTimeoutMs] after the last touch.
 */
class IslandState(var expandTimeoutMs: Long = 6000) {

    data class View(
        val main: IslandActivity?,
        val second: IslandActivity?,
        val alert: IslandAlert?,
        val expanded: Boolean,
    )

    private val activities = LinkedHashMap<String, IslandActivity>()
    private val queue = ArrayDeque<IslandAlert>()
    private var pinned: String? = null
    private var current: IslandAlert? = null
    private var alertEnds = 0L
    private var expanded = false
    private var lastTouch = 0L

    var view: View = View(null, null, null, false)
        private set

    fun upsert(a: IslandActivity) {
        val isNew = a.key !in activities
        activities[a.key] = a
        val pin = pinned?.let { activities[it] }
        if (isNew && pin != null && a.priority < pin.priority) pinned = null
        publish()
    }

    fun remove(key: String) {
        activities.remove(key) ?: return
        if (pinned == key) pinned = null
        if (activities.isEmpty()) expanded = false
        publish()
    }

    fun post(alert: IslandAlert, now: Long) {
        val showing = current
        val queuedAt = queue.indexOfFirst { it.key == alert.key }
        when {
            showing != null && showing.key == alert.key -> {
                current = alert
                alertEnds = now + alert.durationMs
            }
            queuedAt >= 0 -> queue[queuedAt] = alert
            showing == null && !expanded -> {
                current = alert
                alertEnds = now + alert.durationMs
            }
            else -> {
                queue.addLast(alert)
                while (queue.size > MAX_QUEUED) queue.removeFirst()
            }
        }
        publish()
    }

    /** Is an alert with this key showing or waiting? */
    fun has(key: String): Boolean = current?.key == key || queue.any { it.key == key }

    fun dismissAlert(now: Long) {
        if (current == null) return
        next(now)
        publish()
    }

    fun expand(now: Long) {
        if (activities.isEmpty()) return
        current?.let { queue.addFirst(it) }
        current = null
        expanded = true
        lastTouch = now
        publish()
    }

    fun collapse(now: Long) {
        if (!expanded) return
        expanded = false
        if (current == null) next(now)
        publish()
    }

    fun touch(now: Long) {
        lastTouch = now
    }

    fun swap() {
        val other = view.second ?: return
        pinned = if (ranked().first().key == other.key) null else other.key
        publish()
    }

    fun screenOff() {
        expanded = false
        current = null
        queue.clear()
        publish()
    }

    fun tick(now: Long) {
        if (expanded && now >= lastTouch + expandTimeoutMs) {
            collapse(now)
            return
        }
        if (current != null && now >= alertEnds) {
            next(now)
            publish()
        }
    }

    fun nextDeadline(): Long? {
        val alert = if (current != null) alertEnds else null
        val collapse = if (expanded) lastTouch + expandTimeoutMs else null
        return listOfNotNull(alert, collapse).minOrNull()
    }

    private fun next(now: Long) {
        current = queue.removeFirstOrNull()
        current?.let { alertEnds = now + it.durationMs }
    }

    private fun ranked(): List<IslandActivity> =
        activities.values.sortedWith(compareBy<IslandActivity> { it.priority }.thenByDescending { it.startedAt })

    private fun publish() {
        val ranked = ranked()
        val pin = pinned?.let { activities[it] }
        val main = pin ?: ranked.firstOrNull()
        val second = ranked.firstOrNull { it.key != main?.key }
        view = View(main, second, current, expanded)
    }

    companion object {
        const val MAX_QUEUED = 3
    }
}
