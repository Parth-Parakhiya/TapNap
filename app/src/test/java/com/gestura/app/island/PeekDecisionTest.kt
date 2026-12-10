package com.gestura.app.island

import org.junit.Assert.assertEquals
import org.junit.Test

class PeekDecisionTest {

    private fun n(
        pkg: String = "com.chat",
        importance: Int = 3,
        visibility: Int = 0,
        ongoing: Boolean = false,
        groupSummary: Boolean = false,
        category: String? = "msg",
        template: String? = null,
        title: String? = "Sam",
        text: String? = "On my way",
    ) = NotifSnapshot(
        key = "k", pkg = pkg, postedAt = 0, whenMs = 0, category = category, ongoing = ongoing,
        groupSummary = groupSummary, importance = importance, visibility = visibility, title = title,
        text = text, subText = null, usesChronometer = false, countDown = false, progress = 0, progressMax = 0,
        indeterminate = false, callType = 0, template = template, promoted = false, color = 0,
    )

    private fun d(
        x: NotifSnapshot,
        mode: PeekMode = PeekMode.QUIET_ONLY,
        excluded: Set<String> = emptySet(),
        front: String? = "com.other",
        locked: Boolean = false,
    ) = peekDecision(x, mode, excluded, front, locked, ownPkg = "com.gestura.app")

    @Test fun quietNotificationPeeks() = assertEquals(Peek.FULL, d(n()))

    @Test fun highImportancePopsUpOnItsOwnSoNoPeekByDefault() = assertEquals(Peek.NONE, d(n(importance = 4)))

    @Test fun allModePeeksHighImportanceToo() = assertEquals(Peek.FULL, d(n(importance = 4), mode = PeekMode.ALL))

    @Test fun silentNeverPeeks() = assertEquals(Peek.NONE, d(n(importance = 2), mode = PeekMode.ALL))

    @Test fun ongoingGroupSummaryOwnExcludedAndFrontNeverPeek() {
        assertEquals(Peek.NONE, d(n(ongoing = true)))
        assertEquals(Peek.NONE, d(n(groupSummary = true)))
        assertEquals(Peek.NONE, d(n(pkg = "com.gestura.app")))
        assertEquals(Peek.NONE, d(n(), excluded = setOf("com.chat")))
        assertEquals(Peek.NONE, d(n(), front = "com.chat"))
    }

    @Test fun mediaAndCallsAreNotPeeks() {
        assertEquals(Peek.NONE, d(n(template = "android.app.Notification\$MediaStyle")))
        assertEquals(Peek.NONE, d(n(category = "call")))
    }

    @Test fun emptyNotificationNeverPeeks() = assertEquals(Peek.NONE, d(n(title = " ", text = null)))

    @Test
    fun lockScreenFollowsVisibility() {
        assertEquals(Peek.NONE, d(n(visibility = -1), locked = true))
        assertEquals(Peek.APP_ONLY, d(n(visibility = 0), locked = true))
        assertEquals(Peek.FULL, d(n(visibility = 1), locked = true))
    }

    @Test fun appInFrontStillPeeksOnTheLockScreen() = assertEquals(Peek.FULL, d(n(visibility = 1), front = "com.chat", locked = true))
}
