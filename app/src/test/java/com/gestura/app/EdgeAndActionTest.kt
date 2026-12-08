package com.gestura.app

import com.gestura.app.StripGesture.Kind
import org.junit.Assert.assertEquals
import org.junit.Test

class EdgeAndActionTest {

    private val slop = 20f
    private val min = 100f

    private fun move(inward: Float, dy: Float) = EdgeGesture.classify(inward, dy, slop, min)

    @Test
    fun edgeMoves() {
        assertEquals(EdgeGesture.Result.Tap, move(5f, -5f))
        assertEquals(EdgeGesture.Result.Move(EdgeMove.SWIPE_IN), move(160f, 20f))
        assertEquals(EdgeGesture.Result.Move(EdgeMove.SWIPE_IN_UP), move(140f, -120f))
        assertEquals(EdgeGesture.Result.Move(EdgeMove.SWIPE_IN_DOWN), move(140f, 120f))
        assertEquals(EdgeGesture.Result.Move(EdgeMove.SLIDE_UP), move(10f, -150f))
        assertEquals(EdgeGesture.Result.Move(EdgeMove.SLIDE_DOWN), move(-5f, 150f))
        assertEquals(EdgeGesture.Result.Nothing, move(60f, 30f)) // too short
    }

    @Test
    fun statusBarSlideOnlyWhenEnabled() {
        assertEquals(Kind.SLIDE, StripGesture.classify(80f, 5f, slop, ended = false, slideEnabled = true))
        assertEquals(Kind.OTHER, StripGesture.classify(80f, 5f, slop, ended = false, slideEnabled = false))
        assertEquals(Kind.PENDING, StripGesture.classify(30f, 5f, slop, ended = false, slideEnabled = true))
        assertEquals(Kind.SWIPE_DOWN, StripGesture.classify(10f, 80f, slop, ended = false, slideEnabled = true))
        assertEquals(Kind.TAP, StripGesture.classify(2f, 2f, slop, ended = true, slideEnabled = true))
    }

    @Test
    fun actionChoiceRoundTrips() {
        val app = ActionChoice(TapAction.OPEN_APP, "com.example.maps")
        assertEquals(app, ActionChoice.decode(app.encode(), ActionChoice.NONE))
        assertEquals(ActionChoice.of(TapAction.CAMERA), ActionChoice.decode("CAMERA", ActionChoice.NONE))
        // Old settings stored plain names; unknown or incomplete values fall back.
        assertEquals(ActionChoice.of(TapAction.LOCK), ActionChoice.decode("LOCK", ActionChoice.NONE))
        assertEquals(ActionChoice.NONE, ActionChoice.decode("OPEN_APP", ActionChoice.NONE))
        assertEquals(ActionChoice.NONE, ActionChoice.decode("REMOVED_ACTION", ActionChoice.NONE))
    }

    @Test
    fun panelItemsRoundTrip() {
        val items = listOf(PanelItem.Action(TapAction.FLASHLIGHT), PanelItem.App("com.example.notes"))
        assertEquals(items, PanelItem.decodeList(PanelItem.encodeList(items)))
        assertEquals(emptyList<PanelItem>(), PanelItem.decodeList(""))
        // The panel can't contain itself.
        assertEquals(emptyList<PanelItem>(), PanelItem.decodeList("a:SHORTCUTS_PANEL|a:NONE|junk"))
    }

    @Test
    fun gestureKeysAreBackedUpSettings() {
        listOf(GesturePrefs.CHOP_ON, GesturePrefs.edgePosition(Side.LEFT), GesturePrefs.edgeLength(Side.RIGHT), GesturePrefs.BUBBLE_Y, GesturePrefs.PANEL_ITEMS,
            GesturePrefs.CHOP.key, GesturePrefs.edge(Side.LEFT, EdgeMove.SWIPE_IN).key, GesturePrefs.TORCH_LEVEL)
            .forEach {
                assertEquals("$it is a gesture setting", true, GesturePrefs.isGestureKey(it))
                assertEquals("$it is backed up", false, Prefs.isStateKey(it))
            }
    }
}
