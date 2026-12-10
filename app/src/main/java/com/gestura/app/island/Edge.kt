package com.gestura.app.island

/**
 * Reports a setting or connection only when it changes. The first reading after [start] is the
 * baseline, and so is everything during the [quietMs] after it: callbacks that replay the
 * current state when registered aren't news.
 */
class Edge<T>(private val quietMs: Long = 0) {
    private var known = false
    private var value: T? = null
    private var quietUntil = Long.MIN_VALUE

    fun start(now: Long) {
        known = false
        quietUntil = now + quietMs
    }

    /** The new value if this reading is a change worth showing, else null. */
    fun update(v: T, now: Long): T? {
        val news = known && now >= quietUntil && v != value
        known = true
        value = v
        return if (news) v else null
    }
}
