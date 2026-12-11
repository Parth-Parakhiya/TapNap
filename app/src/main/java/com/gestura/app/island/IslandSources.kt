package com.gestura.app.island

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.material.icons.Icons
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Update
import com.gestura.app.GesturePrefs
import com.gestura.app.R
import com.gestura.app.island.IslandImages.image

/** Sends a notification's intent as the island; the island is on screen, so it may open an activity. */
/** [fillIn] adds extras to the intent (a typed reply's results). */
fun PendingIntent.sendFromIsland(context: Context, fillIn: Intent? = null) {
    runCatching {
        val options = ActivityOptions.makeBasic()
        if (Build.VERSION.SDK_INT >= 36) {
            options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS)
        } else if (Build.VERSION.SDK_INT >= 34) {
            @Suppress("DEPRECATION")
            options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        }
        send(context, 0, fillIn, null, null, null, options.toBundle())
    }
}

/**
 * Turns notifications and media sessions into island activities and peeks. Works only while the
 * island is on and notification access is granted; otherwise it keeps nothing.
 */
class IslandSources(private val context: Context, private val island: IslandController) {

    private val media = MediaTracker(
        context,
        pausedTimeoutMs = { GesturePrefs.int(context, GesturePrefs.ISLAND_MEDIA_TIMEOUT_S).coerceIn(5, 600) * 1000L },
        sink = { a -> if (a == null) island.remove(MEDIA_KEY) else island.upsert(a) },
    )
    private val liveKeys = HashSet<String>()
    private val firstSeen = HashMap<String, Long>()
    private val peekSeen = HashMap<String, String>()
    private var active = false

    /** Starts, restarts or stops after the island, its settings or notification access changed. */
    fun sync(on: Boolean) {
        val listener = IslandListener.instance
        val want = on && listener != null
        if (!want) {
            stop()
            return
        }
        active = true
        if (GesturePrefs.on(context, GesturePrefs.ISLAND_LIVE_MEDIA)) media.apply { start(); refresh() } else media.stop()
        val current = listener!!.current()
        // Drop what is gone or switched off, then catch up with what is posted now (without peeking).
        val keys = current.map { liveKey(it.snap.key) }.toSet()
        liveKeys.filter { it !in keys }.forEach { remove(it) }
        current.forEach { posted(it, initial = true) }
    }

    fun stop() {
        active = false
        media.stop()
        liveKeys.toList().forEach { remove(it) }
        firstSeen.clear()
        peekSeen.clear()
        images.clear()
        labels.clear()
    }

    fun posted(n: IslandNotification, initial: Boolean) {
        if (!active) return
        val s = n.snap
        val key = liveKey(s.key)
        val live = parseLive(s)?.takeIf { enabled(it.kind) }
        if (live != null) {
            liveKeys += key
            island.upsert(activity(live, n, key))
        } else if (key in liveKeys) {
            remove(key)
        }

        val signature = listOfNotNull(s.title, s.text).joinToString("\n")
        val again = peekAgain(peekSeen[s.key], signature, n.onlyAlertOnce)
        peekSeen[s.key] = signature
        if (initial || live != null || !again || !GesturePrefs.on(context, GesturePrefs.ISLAND_PEEKS)) return
        val mode = if (GesturePrefs.on(context, GesturePrefs.ISLAND_PEEK_ALL)) PeekMode.ALL else PeekMode.QUIET_ONLY
        val decision = peekDecision(
            s, mode, GesturePrefs.islandPeekExcluded(context), island.frontPkg, island.locked, context.packageName,
        )
        if (decision != Peek.NONE) island.post(peek(n, decision))
    }

    fun removed(key: String) {
        peekSeen.remove(key)
        remove(liveKey(key))
        island.removeAlert(peekKey(key))
    }

    private fun remove(key: String) {
        liveKeys.remove(key)
        firstSeen.remove(key)
        island.remove(key)
    }

    private fun enabled(kind: LiveKind): Boolean = GesturePrefs.on(
        context,
        when (kind) {
            LiveKind.CALL_INCOMING, LiveKind.CALL -> GesturePrefs.ISLAND_LIVE_CALLS
            LiveKind.TIMER, LiveKind.STOPWATCH, LiveKind.RECORDER -> GesturePrefs.ISLAND_LIVE_TIMERS
            LiveKind.NAVIGATION -> GesturePrefs.ISLAND_LIVE_NAV
            LiveKind.LIVE -> GesturePrefs.ISLAND_LIVE_UPDATES
        },
    )

    // Live notifications update often (a download every second); their pictures rarely change.
    private val images = PrintCache<String, ImageBitmap?>(48)
    private val labels = PrintCache<String, String>(48)

    private fun label(pkg: String): String = labels.get(pkg, 0) { IslandImages.appLabel(context, pkg) }

    private fun appImage(pkg: String, size: Int): ImageBitmap? =
        images.get("app:$pkg", size.toLong()) { IslandImages.appIcon(context, pkg, size)?.image() }

    private fun largeImage(key: String, icon: Icon?, size: Int): ImageBitmap? {
        icon ?: return null
        val print = IslandImages.print(context, icon) ?: return IslandImages.of(context, icon, size)?.image()
        return images.get("large:$key", print) { IslandImages.of(context, icon, size)?.image() }
    }

    private fun activity(l: LiveItem, n: IslandNotification, key: String): IslandActivity {
        val notif = n.sbn.notification
        val size = IslandImages.px(context, 48)
        val large by lazy { largeImage(key, notif.getLargeIcon(), size) }
        val accent = notif.color.takeIf { it != 0 && it != Notification.COLOR_DEFAULT }?.toLong()?.and(0xFFFFFFFFL)
        val title = l.title?.takeIf { it.isNotBlank() }
        val text = l.text?.takeIf { it.isNotBlank() }
        val app = label(l.pkg)
        val content = when (l.kind) {
            LiveKind.CALL_INCOMING -> IslandContent(
                Icons.Rounded.Call, title ?: context.getString(R.string.island_call_incoming),
                context.getString(R.string.island_call_incoming), image = large, app = app,
                live = LiveDetail.Call(incoming = true, base = null), actions = callActions(notif, ringing = true),
            )
            LiveKind.CALL -> IslandContent(
                Icons.Rounded.Call, title ?: app, text, image = large, app = app,
                live = LiveDetail.Call(incoming = false, base = l.chronoBase), actions = callActions(notif, ringing = false),
            )
            LiveKind.TIMER, LiveKind.STOPWATCH, LiveKind.RECORDER -> IslandContent(
                if (l.kind == LiveKind.RECORDER) Icons.Rounded.Mic else Icons.Rounded.Timer,
                title ?: app, text, accent = accent, app = app,
                live = LiveDetail.Clock(l.kind, l.chronoBase, l.countDown), actions = actions(notif),
            )
            LiveKind.NAVIGATION -> IslandContent(
                Icons.Rounded.Navigation, title ?: app, text, image = large, app = app,
                live = LiveDetail.Navigation(large), actions = actions(notif),
            )
            LiveKind.LIVE -> IslandContent(
                Icons.Rounded.Update, title ?: app, text, progress = l.progress, accent = accent,
                image = large ?: appImage(l.pkg, size), app = app,
                live = LiveDetail.Progress(l.progress), actions = actions(notif),
            )
        }
        val priority = when (l.kind) {
            LiveKind.CALL_INCOMING -> IslandPriority.CALL_INCOMING
            LiveKind.CALL -> IslandPriority.CALL
            LiveKind.TIMER, LiveKind.STOPWATCH, LiveKind.RECORDER -> IslandPriority.TIMER
            LiveKind.NAVIGATION -> IslandPriority.NAVIGATION
            LiveKind.LIVE -> IslandPriority.LIVE
        }
        // First seen, not last updated: a timer updating every second mustn't jump ahead of others.
        val started = firstSeen.getOrPut(key) { SystemClock.uptimeMillis() }
        return IslandActivity(key, priority, started, content, notif.contentIntent)
    }

    private fun peek(n: IslandNotification, decision: Peek): IslandAlert {
        val s = n.snap
        val notif = n.sbn.notification
        val size = IslandImages.px(context, 48)
        val app = label(s.pkg)
        val appIcon = appImage(s.pkg, size)
        val key = peekKey(s.key)
        val accent = notif.color.takeIf { it != 0 && it != Notification.COLOR_DEFAULT }?.toLong()?.and(0xFFFFFFFFL)
        val content = if (decision == Peek.APP_ONLY) {
            IslandContent(null, app, context.getString(R.string.island_new_notification), image = appIcon, app = app)
        } else {
            val large = largeImage(key, notif.getLargeIcon(), size)
            IslandContent(
                icon = null,
                text = s.title?.takeIf { it.isNotBlank() } ?: app,
                detail = s.text?.takeIf { it.isNotBlank() },
                accent = accent,
                image = large ?: appIcon,
                app = app,
                actions = actions(notif, key, after = { island.finishAlert(key) }),
            )
        }
        return IslandAlert(
            key, content, PEEK_MS, expandable = true, open = notif.contentIntent,
            dismiss = { IslandListener.instance?.cancel(s.key) },
        )
    }

    /**
     * The notification's own buttons. With "Reply from the island" on, the one that takes typing
     * opens a text box under the card ([peekKey] is the card's alert); other buttons that need
     * typed input open the notification instead.
     */
    private fun actions(notif: Notification, peekKey: String? = null, after: () -> Unit = {}): List<IslandAction> {
        val shown = notif.actions.orEmpty().take(3)
        val replyAt = if (peekKey != null && GesturePrefs.on(context, GesturePrefs.ISLAND_REPLY)) {
            replyAction(
                shown.map { a -> ReplySpec(a.semanticAction, a.remoteInputs.orEmpty().any { it.allowFreeFormInput }) },
                Notification.Action.SEMANTIC_ACTION_REPLY,
            )
        } else {
            null
        }
        return shown.mapIndexedNotNull { i, a ->
            val label = a.title?.toString()?.takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
            if (i == replyAt && peekKey != null && a.actionIntent != null) {
                return@mapIndexedNotNull IslandAction(label, null) {
                    island.openReply(peekKey, label) { text -> sendReply(a, text) }
                }
            }
            val intent = if (a.remoteInputs.isNullOrEmpty()) a.actionIntent else notif.contentIntent
            intent ?: return@mapIndexedNotNull null
            IslandAction(label, null) {
                intent.sendFromIsland(context)
                after()
            }
        }
    }

    /** Fills the action's typed input with [text] and sends it, as the notification shade would. */
    private fun sendReply(a: Notification.Action, text: String): Boolean = runCatching {
        val inputs = a.remoteInputs ?: return false
        val results = Bundle()
        inputs.filter { it.allowFreeFormInput }.forEach { results.putCharSequence(it.resultKey, text) }
        val fill = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        RemoteInput.addResultsToIntent(inputs, fill, results)
        RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT)
        a.actionIntent.sendFromIsland(context, fill)
        true
    }.getOrDefault(false)

    private fun callActions(notif: Notification, ringing: Boolean): List<IslandAction> {
        val e = notif.extras
        fun pi(key: String): PendingIntent? =
            if (Build.VERSION.SDK_INT >= 33) e.getParcelable(key, PendingIntent::class.java)
            else @Suppress("DEPRECATION") e.getParcelable(key)
        val decline = pi(Notification.EXTRA_DECLINE_INTENT)
        val hangUp = pi(Notification.EXTRA_HANG_UP_INTENT)
        val answer = pi(Notification.EXTRA_ANSWER_INTENT)
        val found = buildList {
            if (ringing) {
                (decline ?: hangUp)?.let { add(IslandAction(context.getString(R.string.island_call_decline), Icons.Rounded.CallEnd) { it.sendFromIsland(context) }) }
                answer?.let { add(IslandAction(context.getString(R.string.island_call_answer), Icons.Rounded.Call) { it.sendFromIsland(context) }) }
            } else {
                (hangUp ?: decline)?.let { add(IslandAction(context.getString(R.string.island_call_hang_up), Icons.Rounded.CallEnd) { it.sendFromIsland(context) }) }
            }
        }
        return found.ifEmpty { actions(notif) }
    }

    companion object {
        const val MEDIA_KEY = "media"
        const val PEEK_MS = 5000L
        fun liveKey(notificationKey: String) = "n:$notificationKey"
        fun peekKey(notificationKey: String) = "peek:$notificationKey"
    }
}
