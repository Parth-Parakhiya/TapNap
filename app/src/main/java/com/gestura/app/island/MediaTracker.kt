package com.gestura.app.island

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import com.gestura.app.R
import com.gestura.app.island.IslandImages.image

/**
 * Follows the phone's media sessions (needs notification access) and keeps one MEDIA activity
 * up to date: the session that's playing, or the last one paused until the timeout.
 * Playback position isn't polled; the card works it out from the last PlaybackState.
 */
class MediaTracker(
    private val context: Context,
    private val pausedTimeoutMs: () -> Long,
    private val sink: (IslandActivity?) -> Unit,
) {
    private class Tracked(val id: String, val controller: MediaController) {
        var playing = false
        var changedAt = 0L
        lateinit var callback: MediaController.Callback
    }

    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val tracked = LinkedHashMap<String, Tracked>()
    private var nextId = 0
    private var started = false
    private var shownId: String? = null

    // One decoded copy of the current art, so metadata updates don't re-scale it.
    private var artSource: Bitmap? = null
    private var art: Bitmap? = null
    private var artTint: Int? = null

    private val sessions = MediaSessionManager.OnActiveSessionsChangedListener { update(it) }
    private val recheck = Runnable { publish() }

    fun start() {
        if (started) return
        started = runCatching {
            val component = IslandListener.component(context)
            manager.addOnActiveSessionsChangedListener(sessions, component, handler)
            update(manager.getActiveSessions(component))
        }.isSuccess
    }

    fun stop() {
        if (started) runCatching { manager.removeOnActiveSessionsChangedListener(sessions) }
        started = false
        tracked.values.forEach { t -> runCatching { t.controller.unregisterCallback(t.callback) } }
        tracked.clear()
        handler.removeCallbacks(recheck)
        artSource = null
        art = null
        artTint = null
        if (shownId != null) {
            shownId = null
            sink(null)
        }
    }

    /** After the timeout setting changes. */
    fun refresh() = publish()

    private fun update(list: List<MediaController>?) {
        val now = SystemClock.elapsedRealtime()
        val live = list.orEmpty()
        val gone = tracked.values.filter { t -> live.none { it.sessionToken == t.controller.sessionToken } }
        gone.forEach { t ->
            runCatching { t.controller.unregisterCallback(t.callback) }
            tracked.remove(t.id)
        }
        for (c in live) {
            if (tracked.values.any { it.controller.sessionToken == c.sessionToken }) continue
            val t = Tracked("s${nextId++}", c)
            t.playing = isPlaying(c.playbackState)
            t.changedAt = now
            t.callback = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) {
                    val playing = isPlaying(state)
                    if (playing != t.playing) {
                        t.playing = playing
                        t.changedAt = SystemClock.elapsedRealtime()
                    }
                    publish()
                }

                override fun onMetadataChanged(metadata: MediaMetadata?) = publish()

                override fun onSessionDestroyed() {
                    runCatching { c.unregisterCallback(this) }
                    tracked.remove(t.id)
                    publish()
                }
            }
            runCatching { c.registerCallback(t.callback, handler) }
            tracked[t.id] = t
        }
        publish()
    }

    private fun publish() {
        handler.removeCallbacks(recheck)
        val now = SystemClock.elapsedRealtime()
        val timeout = pausedTimeoutMs()
        val usable = tracked.values.filter { title(it.controller.metadata) != null }
        val id = pickMedia(usable.map { MediaCandidate(it.id, it.playing, it.changedAt) }, now, timeout)
        val t = id?.let { tracked[it] }
        if (t == null) {
            if (shownId != null) {
                shownId = null
                sink(null)
            }
            return
        }
        shownId = t.id
        if (!t.playing) handler.postAtTime(recheck, SystemClock.uptimeMillis() + (t.changedAt + timeout - now).coerceAtLeast(0))
        sink(activity(t))
    }

    private fun activity(t: Tracked): IslandActivity {
        val c = t.controller
        val meta = c.metadata
        val state = c.playbackState
        val title = title(meta).orEmpty()
        val artist = meta?.let {
            it.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: it.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?: it.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
        }?.takeIf { it.isNotBlank() }
        loadArt(meta)
        val picture = art?.image()
        val duration = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val actions = state?.actions ?: 0L
        val controls = c.transportControls
        val buttons = buildList {
            if (actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L) {
                add(IslandAction(context.getString(R.string.island_media_previous), Icons.Rounded.SkipPrevious) { controls.skipToPrevious() })
            }
            if (t.playing) {
                add(IslandAction(context.getString(R.string.island_media_pause), Icons.Rounded.Pause) { controls.pause() })
            } else {
                add(IslandAction(context.getString(R.string.island_media_play), Icons.Rounded.PlayArrow) { controls.play() })
            }
            if (actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L) {
                add(IslandAction(context.getString(R.string.island_media_next), Icons.Rounded.SkipNext) { controls.skipToNext() })
            }
        }
        val seek: ((Long) -> Unit)? =
            if (duration > 0 && actions and PlaybackState.ACTION_SEEK_TO != 0L) { ms -> controls.seekTo(ms) } else null
        val detail = LiveDetail.Media(
            title = title,
            artist = artist,
            art = picture,
            tint = artTint,
            playing = t.playing,
            position = state?.position ?: 0L,
            speed = state?.playbackSpeed ?: 1f,
            updatedAt = state?.lastPositionUpdateTime ?: SystemClock.elapsedRealtime(),
            duration = duration,
            seek = seek,
        )
        val content = IslandContent(
            icon = Icons.Rounded.MusicNote,
            text = title,
            detail = artist,
            accent = artTint?.toLong()?.and(0xFFFFFFFFL),
            image = picture,
            app = IslandImages.appLabel(context, c.packageName),
            live = detail,
            actions = buttons,
        )
        return IslandActivity("media", IslandPriority.MEDIA, t.changedAt, content, c.sessionActivity)
    }

    private fun loadArt(meta: MediaMetadata?) {
        val source = meta?.let {
            it.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: it.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: it.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        }
        if (source === artSource) return
        artSource = source
        art = source?.let { IslandImages.scaled(it, IslandImages.px(context, 96)) }
        artTint = art?.let { IslandImages.dominant(it) }
    }

    private fun title(meta: MediaMetadata?): String? =
        meta?.let { it.getString(MediaMetadata.METADATA_KEY_TITLE) ?: it.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) }
            ?.takeIf { it.isNotBlank() }

    private fun isPlaying(state: PlaybackState?) = when (state?.state) {
        PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING,
        PlaybackState.STATE_FAST_FORWARDING, PlaybackState.STATE_REWINDING,
        PlaybackState.STATE_SKIPPING_TO_NEXT, PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
        PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM -> true
        else -> false
    }
}
