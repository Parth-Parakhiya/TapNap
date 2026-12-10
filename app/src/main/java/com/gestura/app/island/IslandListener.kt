package com.gestura.app.island

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** A posted notification as the island reads it: the pure snapshot plus the original for pictures and intents. */
class IslandNotification(val snap: NotifSnapshot, val sbn: StatusBarNotification, val onlyAlertOnce: Boolean)

/**
 * Notification access for the island (opt-in from the island page). It only forwards what it
 * sees to the running island; with the island off or Gestura's service stopped it does nothing.
 * Nothing is stored or logged: text is held only while the island shows it.
 */
class IslandListener : NotificationListenerService() {

    override fun onListenerConnected() {
        instance = this
        IslandController.current?.listenerChanged()
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        IslandController.current?.listenerChanged()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) {
        val c = IslandController.current ?: return
        c.notificationPosted(read(sbn, rankingMap), initial = false)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        IslandController.current?.notificationRemoved(sbn.key)
    }

    /** What is posted right now, for catching up when the island starts. */
    fun current(): List<IslandNotification> = runCatching {
        val ranking = currentRanking
        activeNotifications.orEmpty().map { read(it, ranking) }
    }.getOrDefault(emptyList())

    fun cancel(key: String) {
        runCatching { cancelNotification(key) }
    }

    private fun read(sbn: StatusBarNotification, rankingMap: RankingMap?): IslandNotification {
        val n = sbn.notification
        val e = n.extras
        val rank = Ranking()
        val importance = if (rankingMap?.getRanking(sbn.key, rank) == true) rank.importance else NotificationManager.IMPORTANCE_DEFAULT
        val promoted = Build.VERSION.SDK_INT >= 36 && n.flags and Notification.FLAG_PROMOTED_ONGOING != 0
        val snap = NotifSnapshot(
            key = sbn.key,
            pkg = sbn.packageName,
            postedAt = sbn.postTime,
            whenMs = n.`when`,
            category = n.category,
            ongoing = n.flags and Notification.FLAG_ONGOING_EVENT != 0,
            groupSummary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            importance = importance,
            visibility = n.visibility,
            title = (e.getCharSequence(Notification.EXTRA_TITLE_BIG) ?: e.getCharSequence(Notification.EXTRA_TITLE))?.toString(),
            text = (e.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: e.getCharSequence(Notification.EXTRA_TEXT))?.toString(),
            subText = e.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
            usesChronometer = e.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER),
            countDown = e.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN),
            progress = e.getInt(Notification.EXTRA_PROGRESS),
            progressMax = e.getInt(Notification.EXTRA_PROGRESS_MAX),
            indeterminate = e.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE),
            callType = e.getInt(Notification.EXTRA_CALL_TYPE),
            template = e.getString(Notification.EXTRA_TEMPLATE),
            promoted = promoted,
            color = n.color,
        )
        return IslandNotification(snap, sbn, n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
    }

    companion object {
        @Volatile
        var instance: IslandListener? = null
            private set

        fun component(context: Context) = ComponentName(context, IslandListener::class.java)

        fun granted(context: Context): Boolean = runCatching {
            context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(component(context))
        }.getOrDefault(false)
    }
}
