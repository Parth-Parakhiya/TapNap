package com.gestura.app.island

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import com.gestura.app.GesturePrefs

/**
 * The one app widget the user put in the island. The settings screen picks and binds it (see
 * IslandWidgetSetup); this keeps its view alive and updated while the island is on.
 */
class IslandWidget(private val context: Context) {

    private val host = AppWidgetHost(context, HOST_ID)
    private val manager = AppWidgetManager.getInstance(context)
    private var listening = false
    private var shownId = NO_WIDGET

    /** The widget's view, null when none is set (or it was uninstalled). */
    var view: AppWidgetHostView? = null
        private set

    /** Loads the chosen widget; returns whether there is one to show. */
    fun sync(on: Boolean): Boolean {
        val id = if (on) GesturePrefs.int(context, GesturePrefs.ISLAND_WIDGET_ID) else NO_WIDGET
        val info = if (id == NO_WIDGET) null else runCatching { manager.getAppWidgetInfo(id) }.getOrNull()
        if (info == null) {
            stop()
            return false
        }
        if (id != shownId || view == null) {
            // The island is always dark, so the widget draws its night look.
            val night = Configuration(context.resources.configuration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
            }
            val themed = ContextThemeWrapper(context.createConfigurationContext(night), android.R.style.Theme_DeviceDefault)
            view = runCatching { host.createView(themed, id, info) }.getOrNull()
            shownId = id
        }
        if (!listening) listening = runCatching { host.startListening() }.isSuccess
        return view != null
    }

    fun stop() {
        if (listening) runCatching { host.stopListening() }
        listening = false
        view = null
        shownId = NO_WIDGET
    }

    companion object {
        /** Gestura's widget host; the settings screen allocates ids under the same one. */
        const val HOST_ID = 0x15A4D
        const val NO_WIDGET = -1
    }
}
