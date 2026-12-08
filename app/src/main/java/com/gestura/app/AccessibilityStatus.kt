package com.gestura.app

import android.content.ComponentName
import android.content.Context
import android.provider.Settings

/** Reads which accessibility services are switched on. */
object AccessibilityStatus {

    /** Apps that also act on double-tap; running both makes taps fire twice. */
    private val OTHER_DOUBLE_TAP_APPS = setOf(
        "com.jamworks.doubletaptosleepscreenoff",
        "com.jamworks.hyper.doubletaptosleepscreenoff",
        "com.ah.taplock",
    )

    private fun enabledServices(context: Context): List<ComponentName> =
        Settings.Secure.getString(
            context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        )
            ?.split(':')
            ?.mapNotNull { ComponentName.unflattenFromString(it) }
            .orEmpty()

    fun isGesturaEnabled(context: Context): Boolean =
        ComponentName(context, GesturaService::class.java) in enabledServices(context)

    fun hasConflict(context: Context): Boolean =
        enabledServices(context).any { it.packageName in OTHER_DOUBLE_TAP_APPS }
}
