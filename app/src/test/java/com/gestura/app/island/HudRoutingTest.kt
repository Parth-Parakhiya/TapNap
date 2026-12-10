package com.gestura.app.island

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HudRoutingTest {

    private val a = IslandAlert("hud", IslandContent(null, "Do Not Disturb on"), 1600)

    @Test fun nullSinkFallsBack() = assertFalse(routeHud(null, a))

    @Test fun rejectingSinkFallsBack() = assertFalse(routeHud({ false }, a))

    @Test fun acceptingSinkTakesIt() = assertTrue(routeHud({ true }, a))
}

class IslandAllowedTest {

    private fun allowed(
        on: Boolean = true,
        geoVisible: Boolean = true,
        locked: Boolean = false,
        lockPref: Boolean = true,
        pkg: String? = "a",
        isHome: Boolean = false,
        statusBarHeight: Int = 130,
        excluded: Boolean = false,
    ) = islandAllowed(on, geoVisible, locked, lockPref, pkg, isHome, statusBarHeight, excluded)

    @Test fun shownInANormalApp() = assertTrue(allowed())

    @Test fun hiddenWhenOff() = assertFalse(allowed(on = false))

    @Test fun hiddenInFullscreenApp() = assertFalse(allowed(statusBarHeight = 0))

    @Test fun shownOnHomeEvenWithoutStatusBar() = assertTrue(allowed(pkg = "launcher", isHome = true, statusBarHeight = 0))

    @Test fun hiddenWithShadeOpen() = assertFalse(allowed(pkg = null))

    @Test
    fun lockScreenFollowsPref() {
        assertFalse(allowed(locked = true, lockPref = false, pkg = null, statusBarHeight = 0))
        assertTrue(allowed(locked = true, lockPref = true, pkg = null, statusBarHeight = 0))
    }

    @Test fun hiddenInExcludedApp() = assertFalse(allowed(excluded = true))

    @Test fun hiddenWhenGeometryInvisible() = assertFalse(allowed(geoVisible = false))
}
