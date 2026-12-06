package com.tapnap.app

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable

/** Launchable apps, for the per-app exclusion list. */
object InstalledApps {

    data class App(val packageName: String, val label: String, val isGame: Boolean)

    fun launchable(context: Context): List<App> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName != context.packageName }
            .map { App(it.packageName, it.loadLabel(pm).toString(), it.isGame()) }
            .sortedBy { it.label.lowercase() }
    }

    fun icon(context: Context, packageName: String, sizePx: Int): Bitmap? = runCatching {
        context.packageManager.getApplicationIcon(packageName).toBitmap(sizePx)
    }.getOrNull()

    fun isGame(context: Context, packageName: String): Boolean = runCatching {
        context.packageManager.getApplicationInfo(packageName, 0).isGame()
    }.getOrDefault(false)

    private fun ApplicationInfo.isGame(): Boolean = category == ApplicationInfo.CATEGORY_GAME

    private fun Drawable.toBitmap(size: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        setBounds(0, 0, size, size)
        draw(Canvas(bitmap))
        return bitmap
    }
}
