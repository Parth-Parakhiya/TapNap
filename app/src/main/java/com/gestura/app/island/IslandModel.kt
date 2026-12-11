package com.gestura.app.island

import android.app.PendingIntent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector

/** Live activities, most important first: the first one present takes the island. */
enum class IslandPriority { CALL_INCOMING, CALL, TIMER, NAVIGATION, LIVE, MEDIA, CHARGING }

/** A button on an expanded card. */
class IslandAction(val label: String, val icon: ImageVector?, val run: () -> Unit)

/** The richer card an activity or peek draws when it knows what it is. */
sealed interface LiveDetail {
    /** [updatedAt] is SystemClock.elapsedRealtime() of [position], as PlaybackState reports it. */
    data class Media(
        val title: String,
        val artist: String?,
        val art: ImageBitmap?,
        val tint: Int?,
        val playing: Boolean,
        val position: Long,
        val speed: Float,
        val updatedAt: Long,
        val duration: Long,
        val seek: ((Long) -> Unit)?,
    ) : LiveDetail

    /** Timer, stopwatch or recorder. [base] is wall-clock time (counts up from it, or down to it). */
    data class Clock(val kind: LiveKind, val base: Long?, val countDown: Boolean) : LiveDetail

    data class Call(val incoming: Boolean, val base: Long?) : LiveDetail

    data class Navigation(val image: ImageBitmap?) : LiveDetail

    data class Progress(val fraction: Float?) : LiveDetail

    data class Charging(val level: Int, val watts: Double?, val volts: Double?, val celsius: Double?, val fullIn: String?) :
        LiveDetail

    /** Media volume, 0..1; [set] moves it while the level bar is dragged. */
    data class Volume(val fraction: Float, val set: (Float) -> Unit) : LiveDetail
}

/**
 * What the island shows for an activity or alert. [accent] is an ARGB colour; null uses the theme.
 * [image] is a picture that stands for the item (album art, a caller's photo, an app icon).
 */
data class IslandContent(
    val icon: ImageVector?,
    val text: String,
    val detail: String? = null,
    val progress: Float? = null,
    val accent: Long? = null,
    val image: ImageBitmap? = null,
    val app: String? = null,
    val live: LiveDetail? = null,
    val actions: List<IslandAction> = emptyList(),
)

/** Something that lasts (music, a call, charging) until its source removes it. */
data class IslandActivity(
    val key: String,
    val priority: IslandPriority,
    val startedAt: Long,
    val content: IslandContent,
    val open: PendingIntent? = null,
)

/**
 * Something that passes: shown for [durationMs], then the island goes back to its activity.
 * An [expandable] alert (a notification peek) opens into a card on tap and stays while open;
 * [dismiss] removes its source (the notification) when it's swiped away.
 */
data class IslandAlert(
    val key: String,
    val content: IslandContent,
    val durationMs: Long,
    val expandable: Boolean = false,
    val open: PendingIntent? = null,
    val dismiss: (() -> Unit)? = null,
)
