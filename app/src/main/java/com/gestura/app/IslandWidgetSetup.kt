package com.gestura.app

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import com.gestura.app.island.IslandWidget

/**
 * Putting an app widget in the island, the way a home screen does: pick a provider, get Android's
 * permission to bind it (asked once per app), let the widget configure itself, then keep its id.
 * The island's service shows whatever id is saved.
 */
object IslandWidgetSetup {

    const val REQUEST_CONFIGURE = 0x15A4

    /** The id waiting for its configure screen, so a cancel can give it back. */
    private var pending = IslandWidget.NO_WIDGET

    private fun host(context: Context) = AppWidgetHost(context.applicationContext, IslandWidget.HOST_ID)

    private fun manager(context: Context) = AppWidgetManager.getInstance(context)

    /** Widgets made for the home screen, by name. */
    fun providers(context: Context): List<AppWidgetProviderInfo> =
        runCatching { manager(context).installedProviders }.getOrDefault(emptyList())
            .filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 }
            .sortedBy { it.loadLabel(context.packageManager).lowercase() }

    /**
     * Starts with [info]: returns a new id, and the intent asking the user to allow binding when
     * Android needs that (null when already allowed and bound).
     */
    fun start(context: Context, info: AppWidgetProviderInfo): Pair<Int, Intent?> {
        val id = host(context).allocateAppWidgetId()
        val bound = runCatching { manager(context).bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null) }.getOrDefault(false)
        if (bound) return id to null
        return id to Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
    }

    /** After binding: opens the widget's own setup screen if it has one, else saves it. */
    fun bound(activity: Activity, id: Int) {
        val info = runCatching { manager(activity).getAppWidgetInfo(id) }.getOrNull()
        if (info == null) {
            cancel(activity, id)
            return
        }
        val optional = info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
        if (info.configure != null && !optional) {
            pending = id
            val started = runCatching {
                host(activity).startAppWidgetConfigureActivityForResult(activity, id, 0, REQUEST_CONFIGURE, null)
            }.isSuccess
            if (!started) {
                pending = IslandWidget.NO_WIDGET
                cancel(activity, id)
            }
        } else {
            save(activity, id)
        }
    }

    /** From MainActivity.onActivityResult; true if it was the widget's setup screen. */
    fun onResult(context: Context, requestCode: Int, resultCode: Int): Boolean {
        if (requestCode != REQUEST_CONFIGURE) return false
        val id = pending
        pending = IslandWidget.NO_WIDGET
        if (id == IslandWidget.NO_WIDGET) return true
        if (resultCode == Activity.RESULT_OK) save(context, id) else cancel(context, id)
        return true
    }

    fun cancel(context: Context, id: Int) {
        runCatching { host(context).deleteAppWidgetId(id) }
    }

    /** Takes the widget out of the island. */
    fun remove(context: Context) {
        val old = GesturePrefs.int(context, GesturePrefs.ISLAND_WIDGET_ID)
        if (old != IslandWidget.NO_WIDGET) cancel(context, old)
        Prefs.of(context).edit().putInt(GesturePrefs.ISLAND_WIDGET_ID, IslandWidget.NO_WIDGET).apply()
    }

    private fun save(context: Context, id: Int) {
        val old = GesturePrefs.int(context, GesturePrefs.ISLAND_WIDGET_ID)
        if (old != IslandWidget.NO_WIDGET && old != id) cancel(context, old)
        Prefs.of(context).edit().putInt(GesturePrefs.ISLAND_WIDGET_ID, id).apply()
    }

    /** The saved widget's name, or null. */
    fun label(context: Context): String? {
        val id = GesturePrefs.int(context, GesturePrefs.ISLAND_WIDGET_ID)
        if (id == IslandWidget.NO_WIDGET) return null
        return runCatching { manager(context).getAppWidgetInfo(id)?.loadLabel(context.packageManager) }.getOrNull()
    }
}
