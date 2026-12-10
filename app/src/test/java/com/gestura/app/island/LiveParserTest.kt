package com.gestura.app.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveParserTest {

    private fun n(
        pkg: String = "com.example",
        category: String? = null,
        ongoing: Boolean = true,
        whenMs: Long = 5000,
        usesChronometer: Boolean = false,
        countDown: Boolean = false,
        progress: Int = 0,
        progressMax: Int = 0,
        indeterminate: Boolean = false,
        callType: Int = 0,
        template: String? = null,
        promoted: Boolean = false,
        title: String? = "Title",
        text: String? = "Text",
    ) = NotifSnapshot(
        key = "k", pkg = pkg, postedAt = 1000, whenMs = whenMs, category = category, ongoing = ongoing,
        groupSummary = false, importance = 3, visibility = 1, title = title, text = text, subText = null,
        usesChronometer = usesChronometer, countDown = countDown, progress = progress,
        progressMax = progressMax, indeterminate = indeterminate, callType = callType,
        template = template, promoted = promoted, color = 0,
    )

    @Test fun incomingCallStyle() = assertEquals(LiveKind.CALL_INCOMING, parseLive(n(callType = 1))?.kind)

    @Test fun ongoingCallCountsUpFromWhen() {
        val l = parseLive(n(callType = 2, usesChronometer = true, whenMs = 7000))!!
        assertEquals(LiveKind.CALL, l.kind)
        assertEquals(7000L, l.chronoBase)
    }

    @Test fun ongoingCallCategoryWithoutCallStyle() =
        assertEquals(LiveKind.CALL, parseLive(n(category = "call"))?.kind)

    @Test fun clockTimerCountsDown() {
        val l = parseLive(n(pkg = "com.google.android.deskclock", usesChronometer = true, countDown = true, whenMs = 65000))!!
        assertEquals(LiveKind.TIMER, l.kind)
        assertEquals(true, l.countDown)
        assertEquals(65000L, l.chronoBase)
    }

    @Test fun clockStopwatchCountsUp() =
        assertEquals(LiveKind.STOPWATCH, parseLive(n(pkg = "com.google.android.deskclock", usesChronometer = true))?.kind)

    @Test fun pausedClockTimerStillShowsWithoutTicking() {
        val l = parseLive(n(pkg = "com.google.android.deskclock"))!!
        assertEquals(LiveKind.TIMER, l.kind)
        assertNull(l.chronoBase)
    }

    @Test fun countDownAnywhereIsATimer() =
        assertEquals(LiveKind.TIMER, parseLive(n(usesChronometer = true, countDown = true))?.kind)

    @Test fun recorder() =
        assertEquals(LiveKind.RECORDER, parseLive(n(pkg = "com.google.android.apps.recorder", usesChronometer = true))?.kind)

    @Test fun navigationByCategoryOrMaps() {
        assertEquals(LiveKind.NAVIGATION, parseLive(n(category = "navigation"))?.kind)
        assertEquals(LiveKind.NAVIGATION, parseLive(n(pkg = "com.google.android.apps.maps"))?.kind)
    }

    @Test fun promotedLiveUpdate() = assertEquals(LiveKind.LIVE, parseLive(n(promoted = true))?.kind)

    @Test fun progressStyle() =
        assertEquals(LiveKind.LIVE, parseLive(n(template = "android.app.Notification\$ProgressStyle", progress = 3, progressMax = 10))?.kind)

    @Test fun ongoingWithProgress() {
        val l = parseLive(n(progress = 25, progressMax = 100))!!
        assertEquals(LiveKind.LIVE, l.kind)
        assertEquals(0.25f, l.progress!!, 0.001f)
    }

    @Test fun plainForegroundServiceIsIgnored() = assertNull(parseLive(n()))

    @Test fun indeterminateProgressIsIgnored() = assertNull(parseLive(n(progressMax = 100, indeterminate = true)))

    @Test fun mediaIsLeftToMediaSessions() =
        assertNull(parseLive(n(template = "android.app.Notification\$MediaStyle", promoted = true)))

    @Test fun finishedNotOngoingIsIgnored() = assertNull(parseLive(n(ongoing = false, progress = 5, progressMax = 10)))
}
