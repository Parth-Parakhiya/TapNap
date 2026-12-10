package com.gestura.app.island

import android.app.PendingIntent
import androidx.compose.ui.graphics.vector.ImageVector

/** Live activities, most important first: the first one present takes the island. */
enum class IslandPriority { CALL_INCOMING, CALL, TIMER, NAVIGATION, MEDIA, CHARGING }

/** What the island shows for an activity or alert. [accent] is an ARGB colour; null uses the theme. */
data class IslandContent(
    val icon: ImageVector?,
    val text: String,
    val detail: String? = null,
    val progress: Float? = null,
    val accent: Long? = null,
)

/** Something that lasts (music, a call, charging) until its source removes it. */
data class IslandActivity(
    val key: String,
    val priority: IslandPriority,
    val startedAt: Long,
    val content: IslandContent,
    val open: PendingIntent? = null,
)

/** Something that passes: shown for [durationMs], then the island goes back to its activity. */
data class IslandAlert(val key: String, val content: IslandContent, val durationMs: Long)
