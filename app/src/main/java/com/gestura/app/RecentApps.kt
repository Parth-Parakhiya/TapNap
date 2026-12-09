package com.gestura.app

import android.content.Context
import android.content.Intent
import android.view.inputmethod.InputMethodManager
import androidx.core.content.edit

/**
 * The apps the user switched to most recently, for the shortcuts panel's
 * "Recent" row. Learned from the window changes the accessibility service
 * already receives (no usage-access permission). Off until the user turns it
 * on in the panel settings, as the accessibility disclosure explains. The list
 * stays on this phone: it's kept with device state, which isn't backed up, and
 * wiped when the row is turned off. Main thread only.
 */
object RecentApps {
    private const val MAX = 12
    private const val SYSTEM_UI = "com.android.systemui"
    private const val KEY = "recent_apps"

    private var cache: List<String>? = null
    private val launchable = HashMap<String, Boolean>()
    private var notApps: Set<String>? = null

    /** The app in front right now (or the launcher), so the panel doesn't offer it. */
    var current: String? = null
        private set

    /** A window of [pkg] came to the front. */
    fun onForeground(context: Context, pkg: String) {
        if (pkg == context.packageName || pkg == SYSTEM_UI) return // our overlays, the shade
        current = pkg
        if (!enabled(context) || pkg in notApps(context) || !isLaunchable(context, pkg)) return
        val list = get(context)
        if (list.firstOrNull() == pkg) return
        save(context, (listOf(pkg) + list.filter { it != pkg }).take(MAX))
    }

    /** Most recent first; empty when the row is off. */
    fun get(context: Context): List<String> {
        if (!enabled(context)) {
            if (cache?.isNotEmpty() != false) save(context, emptyList())
            return emptyList()
        }
        return cache ?: Prefs.state(context).getString(KEY, null)
            .orEmpty().split(',').filter { it.isNotEmpty() }
            .also { cache = it }
    }

    /** For the panel: the last [count] apps other than the one in front. */
    fun forPanel(context: Context, count: Int): List<String> = get(context)
        .filter { it != current && context.packageManager.getLaunchIntentForPackage(it) != null } // still installed
        .take(count)

    private fun enabled(context: Context) = GesturePrefs.on(context, GesturePrefs.PANEL_RECENTS)

    private fun save(context: Context, list: List<String>) {
        cache = list
        Prefs.state(context).edit {
            if (list.isEmpty()) remove(KEY) else putString(KEY, list.joinToString(","))
        }
    }

    private fun isLaunchable(context: Context, pkg: String): Boolean = launchable.getOrPut(pkg) {
        context.packageManager.getLaunchIntentForPackage(pkg) != null
    }

    /** Home screens and keyboards come to the front too, but aren't apps you switch to. */
    private fun notApps(context: Context): Set<String> = notApps ?: buildSet {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        context.packageManager.queryIntentActivities(home, 0).forEach { add(it.activityInfo.packageName) }
        context.getSystemService(InputMethodManager::class.java)?.inputMethodList?.forEach { add(it.packageName) }
    }.also { notApps = it }
}
