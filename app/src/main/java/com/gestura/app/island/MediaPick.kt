package com.gestura.app.island

/** A media session as the island weighs it; [changedAt] is when it last started or stopped playing. */
data class MediaCandidate(val id: String, val playing: Boolean, val changedAt: Long)

/**
 * Which session the island shows: the newest one playing, else the newest paused one until
 * [pausedTimeoutMs] after it paused, else none.
 */
fun pickMedia(candidates: List<MediaCandidate>, now: Long, pausedTimeoutMs: Long): String? {
    candidates.filter { it.playing }.maxByOrNull { it.changedAt }?.let { return it.id }
    return candidates.filter { now - it.changedAt < pausedTimeoutMs }.maxByOrNull { it.changedAt }?.id
}
