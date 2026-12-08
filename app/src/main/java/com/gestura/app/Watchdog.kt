package com.gestura.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.app.Notification

/**
 * Android sometimes switches accessibility services off (after a crash, some
 * updates, or by the user). A periodic job notices and posts one notification
 * per "off" episode, so double-tap never silently stops working.
 */
object Watchdog {

    enum class State { OK, OFF, STOPPED }

    private const val JOB_ID = 1
    private const val NOTIFICATION_ID = 1
    private const val CHANNEL_ID = "service_status"
    private const val KEY_LAST_NOTIFIED = "watchdog_last_notified"
    private const val KEY_STOPPED_SINCE = "watchdog_stopped_since"
    private const val STOPPED_GRACE_MS = 30_000L
    private const val PERIOD_MS = 15 * 60 * 1000L

    fun schedule(context: Context) {
        val jobs = context.getSystemService(JobScheduler::class.java)
        if (jobs.getPendingJob(JOB_ID) != null) return
        jobs.schedule(
            JobInfo.Builder(JOB_ID, ComponentName(context, WatchdogJob::class.java))
                .setPeriodic(PERIOD_MS)
                .setPersisted(true)
                .build()
        )
    }

    fun state(context: Context): State = when {
        !AccessibilityStatus.isGesturaEnabled(context) -> State.OFF
        GesturaService.instance == null -> State.STOPPED
        else -> State.OK
    }

    fun check(context: Context) {
        val prefs = Prefs.state(context)
        val state = state(context)

        // Only remind people who finished setup and had Gestura running on this
        // phone: someone who declined access or never turned it on isn't nagged.
        val watching = Prefs.remind(context) && Prefs.onboarded(context) && Prefs.everEnabled(context)
        if (state == State.OK || !watching) {
            context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
            prefs.edit()
                .putString(KEY_LAST_NOTIFIED, State.OK.name)
                .remove(KEY_STOPPED_SINCE)
                .apply()
            return
        }
        if (state == State.STOPPED) {
            // Android binds the service a moment after it's switched on (and
            // after app updates); only a stop that lasts is a problem.
            val now = System.currentTimeMillis()
            val since = prefs.getLong(KEY_STOPPED_SINCE, 0L)
            if (since == 0L) {
                prefs.edit().putLong(KEY_STOPPED_SINCE, now).apply()
                return
            }
            if (now - since < STOPPED_GRACE_MS) return
        } else {
            prefs.edit().remove(KEY_STOPPED_SINCE).apply()
        }
        if (prefs.getString(KEY_LAST_NOTIFIED, State.OK.name) == state.name) return

        if (notify(context, state)) {
            prefs.edit().putString(KEY_LAST_NOTIFIED, state.name).apply()
        }
    }

    private fun notify(context: Context, state: State): Boolean {
        // The runtime notification permission exists only on Android 13+;
        // on 12/12L notifications are allowed by default.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return false

        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notif_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            )
        )

        val (title, text) = when (state) {
            State.STOPPED -> R.string.notif_stopped_title to R.string.notif_stopped_text
            else -> R.string.notif_off_title to R.string.notif_off_text
        }
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_gestura)
            .setContentTitle(context.getString(title))
            .setContentText(context.getString(text))
            .setStyle(Notification.BigTextStyle().bigText(context.getString(text)))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
        return true
    }
}

class WatchdogJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Watchdog.check(this)
        return false
    }

    override fun onStopJob(params: JobParameters): Boolean = false
}
