package com.gestura.app.island

import org.junit.Assert.assertEquals
import org.junit.Test

class PrintCacheTest {

    @Test
    fun remakesOnlyWhenThePrintChanges() {
        val c = PrintCache<String, String>(4)
        var made = 0
        fun get(print: Long) = c.get("n1", print) { made++; "img$made" }
        assertEquals("img1", get(7))
        assertEquals("img1", get(7))
        assertEquals("img2", get(8))
        assertEquals(2, made)
    }

    @Test
    fun keepsTheMostRecentlyUsed() {
        val c = PrintCache<String, Int>(2)
        var made = 0
        c.get("a", 0) { ++made }
        c.get("b", 0) { ++made }
        c.get("a", 0) { ++made } // a is now newest
        c.get("c", 0) { ++made } // drops b
        assertEquals(3, made)
        c.get("a", 0) { ++made }
        assertEquals(3, made)
        c.get("b", 0) { ++made }
        assertEquals(4, made)
    }

    @Test
    fun nullResultsAreKeptToo() {
        val c = PrintCache<String, String?>(2)
        var made = 0
        c.get("x", 1) { made++; null }
        c.get("x", 1) { made++; null }
        assertEquals(1, made)
    }
}
