package com.gestura.app.island

/**
 * Remembers the last value made for each key with a fingerprint of what it was made from, and
 * makes it again only when the fingerprint changes. Keeps the [max] most recently used keys.
 * Main thread only.
 */
class PrintCache<K, V>(private val max: Int) {

    private class Entry<V>(val print: Long, val value: V)

    private val entries = object : LinkedHashMap<K, Entry<V>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, Entry<V>>?) = size > max
    }

    fun get(key: K, print: Long, make: () -> V): V {
        entries[key]?.let { if (it.print == print) return it.value }
        val value = make()
        entries[key] = Entry(print, value)
        return value
    }

    fun clear() = entries.clear()
}
