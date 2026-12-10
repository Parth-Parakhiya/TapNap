package com.gestura.app.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HitTargetsTest {

    private fun button(id: String, box: Box) = HitTargets.Button(id, box) {}

    @Test
    fun hitFindsTheTargetUnderTheFinger() {
        val t = HitTargets()
        t.set(button("play", Box(100, 100, 150, 150)))
        t.set(button("next", Box(200, 100, 250, 150)))
        assertEquals("next", t.hit(220f, 120f)?.id)
        assertNull(t.hit(170f, 120f))
    }

    @Test
    fun laterTargetsWinWhereTheyOverlap() {
        val t = HitTargets()
        t.set(HitTargets.Seek("seek", Box(0, 0, 400, 60)) {})
        t.set(button("play", Box(180, 10, 220, 50)))
        assertEquals("play", t.hit(200f, 30f)?.id)
        assertEquals("seek", t.hit(20f, 30f)?.id)
    }

    @Test
    fun slopMakesSmallTargetsEasierToHit() {
        val t = HitTargets()
        t.set(button("x", Box(100, 100, 120, 120)))
        assertNull(t.hit(95f, 110f))
        assertEquals("x", t.hit(95f, 110f, slop = 8)?.id)
    }

    @Test
    fun removedAndClearedTargetsStopHitting() {
        val t = HitTargets()
        t.set(button("a", Box(0, 0, 10, 10)))
        t.set(button("b", Box(20, 0, 30, 10)))
        t.remove("a")
        assertNull(t.hit(5f, 5f))
        t.clear()
        assertNull(t.hit(25f, 5f))
    }

    @Test
    fun reRegisteringMovesATarget() {
        val t = HitTargets()
        t.set(button("a", Box(0, 0, 10, 10)))
        t.set(button("a", Box(50, 0, 60, 10)))
        assertNull(t.hit(5f, 5f))
        assertEquals("a", t.hit(55f, 5f)?.id)
    }

    @Test
    fun seekFractionFollowsTheFingerAndClamps() {
        val b = Box(100, 0, 300, 10)
        assertEquals(0.5f, seekFraction(200f, b), 0.001f)
        assertEquals(0f, seekFraction(50f, b), 0.001f)
        assertEquals(1f, seekFraction(400f, b), 0.001f)
    }
}
