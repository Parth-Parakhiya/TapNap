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
 *  - expanded needs an activity or an expandable alert (a peek), and collapses
 *    [expandTimeoutMs] after the last touch; an open peek doesn't time out on its own, and
 *    closing it finishes it;
 *  - charging is quiet: it shows only when nothing else is active and [keepCharging] is on;
 *  - with a [widget] set, expanding with nothing else to show opens the widget card, which stays
 *    until it is closed, whatever activities come and go.
 */
class IslandState(var expandTimeoutMs: Long = 6000) {

    /** While the user types a reply under the card, the card doesn't time out. */
    var holdOpen = false

    data class View(
        val main: IslandActivity?,
        val second: IslandActivity?,
        val alert: IslandAlert?,
        val expanded: Boolean,
        /** A widget is set, so the idle island can open it. */
        val widget: Boolean = false,
        /** The open card is the widget's. */
        val widgetOpen: Boolean = false,
    )

    private val activities = LinkedHashMap<String, IslandActivity>()
    private val queue = ArrayDeque<IslandAlert>()
    private var pinned: String? = null
    private var current: IslandAlert? = null
    private var alertEnds = 0L
    private var expanded = false
    private var lastTouch = 0L
    private var widgetOpen = false

    var widget = false
        set(value) {
            field = value
            if (!value && widgetOpen) {
                widgetOpen = false
                expanded = false
            }
            publish()
        }

    var view: View = View(null, null, null, false)
        private set

    var keepCharging = true
        set(value) {
            field = value
            if (expanded && !widgetOpen && current == null && visible().isEmpty()) expanded = false
            publish()
        }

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
        if (expanded && !widgetOpen && current == null && visible().isEmpty()) expanded = false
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
        expanded = false
        next(now)
        publish()
    }

    /** Takes away an alert whose source is gone (a notification removed elsewhere). */
    fun removeAlert(key: String, now: Long) {
        if (current?.key == key) {
            expanded = false
            next(now)
        } else {
            queue.removeAll { it.key == key }
        }
        publish()
    }

    fun expand(now: Long) {
        if (current?.expandable == true) {
            expanded = true
            lastTouch = now
            publish()
            return
        }
        if (visible().isEmpty()) {
            if (!widget || current != null) return
            widgetOpen = true
            expanded = true
            lastTouch = now
            publish()
            return
        }
        current?.let { queue.addFirst(it) }
        current = null
        expanded = true
        lastTouch = now
        publish()
    }

    fun collapse(now: Long) {
        if (!expanded) return
        expanded = false
        widgetOpen = false
        next(now) // an open peek is done once closed; otherwise the next alert in line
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
        widgetOpen = false
        current = null
        queue.clear()
        publish()
    }

    fun tick(now: Long) {
        if (expanded && !holdOpen && now >= lastTouch + expandTimeoutMs) {
            collapse(now)
            return
        }
        if (current != null && !expanded && now >= alertEnds) {
            next(now)
            publish()
        }
    }

    fun nextDeadline(): Long? {
        val alert = if (current != null && !expanded) alertEnds else null
        val collapse = if (expanded && !holdOpen) lastTouch + expandTimeoutMs else null
        return listOfNotNull(alert, collapse).minOrNull()
    }

    private fun next(now: Long) {
        current = queue.removeFirstOrNull()
        current?.let { alertEnds = now + it.durationMs }
    }

    private fun visible(): List<IslandActivity> {
        val others = activities.values.filter { it.priority != IslandPriority.CHARGING }
        return if (others.isNotEmpty() || !keepCharging) others else activities.values.toList()
    }

    private fun ranked(): List<IslandActivity> =
        visible().sortedWith(compareBy<IslandActivity> { it.priority }.thenByDescending { it.startedAt })

    private fun publish() {
        val ranked = ranked()
        val pin = pinned?.let { p -> ranked.firstOrNull { it.key == p } }
        val main = pin ?: ranked.firstOrNull()
        val second = ranked.firstOrNull { it.key != main?.key }
        view = View(main, second, current, expanded, widget, widgetOpen)
    }

    companion object {
        const val MAX_QUEUED = 3
    }
}
