package com.gestura.app.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EdgeTest {

    @Test
    fun firstReadingIsTheBaseline() {
        val e = Edge<Boolean>()
        assertNull(e.update(true, 0))
        assertNull(e.update(true, 10))
        assertEquals(false, e.update(false, 20))
    }

    @Test
    fun readingsDuringTheQuietStartOnlySetTheBaseline() {
        val e = Edge<Boolean>(quietMs = 1000)
        e.start(0)
        assertNull(e.update(false, 100)) // callbacks replaying the current state on register
        assertNull(e.update(true, 900))
        assertNull(e.update(true, 1500))
        assertEquals(false, e.update(false, 1600))
    }

    @Test
    fun startForgetsTheBaselineButResetDoesnt() {
        val e = Edge<Int>()
        e.update(1, 0)
        e.start(0)
        assertNull(e.update(2, 1))
        assertEquals(3, e.update(3, 2))
    }
}
