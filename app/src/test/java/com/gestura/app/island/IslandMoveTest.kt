package com.gestura.app.island

import org.junit.Assert.assertEquals
import org.junit.Test

class IslandMoveTest {

    private val act = IslandActivity("m", IslandPriority.MEDIA, 0, IslandContent(null, "Song"))
    private val peek = IslandAlert("p", IslandContent(null, "Sam"), 5000, expandable = true)
    private val plain = IslandAlert("a", IslandContent(null, "Ring"), 2000)

    private fun v(main: IslandActivity? = null, alert: IslandAlert? = null, expanded: Boolean = false) =
        IslandState.View(main, null, alert, expanded)

    @Test
    fun tapOpensTheCardThenTheApp() {
        assertEquals(IslandMove.EXPAND, islandMove(IslandGesture.TAP, v(main = act)))
        assertEquals(IslandMove.OPEN_MAIN, islandMove(IslandGesture.TAP, v(main = act, expanded = true)))
        assertEquals(IslandMove.EXPAND, islandMove(IslandGesture.TAP, v(main = act, alert = peek)))
        assertEquals(IslandMove.OPEN_ALERT, islandMove(IslandGesture.TAP, v(alert = peek, expanded = true)))
    }

    @Test
    fun tapOnAPlainAlertDismissesIt() = assertEquals(IslandMove.DISMISS, islandMove(IslandGesture.TAP, v(main = act, alert = plain)))

    @Test
    fun holdOpensTheAppStraightAway() {
        assertEquals(IslandMove.OPEN_MAIN, islandMove(IslandGesture.LONG_PRESS, v(main = act)))
        assertEquals(IslandMove.OPEN_ALERT, islandMove(IslandGesture.LONG_PRESS, v(alert = peek)))
        assertEquals(IslandMove.NONE, islandMove(IslandGesture.LONG_PRESS, v(main = act, expanded = true)))
    }

    @Test
    fun swipesExpandCollapseAndClear() {
        assertEquals(IslandMove.EXPAND, islandMove(IslandGesture.SWIPE_DOWN, v(main = act)))
        assertEquals(IslandMove.COLLAPSE, islandMove(IslandGesture.SWIPE_UP, v(main = act, expanded = true)))
        assertEquals(IslandMove.DISMISS, islandMove(IslandGesture.SWIPE_UP, v(alert = plain)))
        assertEquals(IslandMove.CLEAR, islandMove(IslandGesture.SWIPE_LEFT, v(alert = peek)))
    }

    @Test fun nothingToDoWhenIdle() = assertEquals(IslandMove.NONE, islandMove(IslandGesture.TAP, v()))

    @Test
    fun idleTapOpensTheWidgetOnlyWhenOneIsSet() {
        assertEquals(IslandMove.NONE, islandMove(IslandGesture.TAP, v()))
        assertEquals(IslandMove.EXPAND, islandMove(IslandGesture.TAP, IslandState.View(null, null, null, false, widget = true)))
        assertEquals(IslandMove.EXPAND, islandMove(IslandGesture.SWIPE_DOWN, IslandState.View(null, null, null, false, widget = true)))
    }

    @Test
    fun tapOnTheOpenWidgetClosesIt() {
        val open = IslandState.View(act, null, null, true, widget = true, widgetOpen = true)
        assertEquals(IslandMove.COLLAPSE, islandMove(IslandGesture.TAP, open))
        assertEquals(IslandMove.NONE, islandMove(IslandGesture.LONG_PRESS, open))
    }
}
