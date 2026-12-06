package com.tapnap.app

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Decides whether the launcher is showing something other than the plain home
 * screen (app drawer, recents, …), where a double tap must not lock.
 *
 * Two layers:
 *  1. Known view names for the Pixel Launcher and other Launcher3-based
 *     launchers (Lawnchair, …). Verified on a Pixel running Android 17.
 *  2. A launcher-independent fallback: any visible, scrollable grid of at
 *     least [MIN_ROWS]×[MIN_COLS] covering most of the screen is treated as an
 *     app drawer. Home-screen pages aren't grids, so they don't match. This
 *     covers launchers whose view names we don't know (Nova, Niagara, …).
 */
object LauncherGuard {

    private val LAUNCHER3_IDS = listOf("apps_view", "overview_panel")

    const val MIN_ROWS = 4
    const val MIN_COLS = 3
    const val MIN_HEIGHT_FRACTION = 0.5f
    private const val MAX_DEPTH = 30

    /** Returns a short reason when blocked, or null when this is the plain home screen. */
    fun blockReason(
        root: AccessibilityNodeInfo,
        homePackage: String,
        screenHeight: Int,
        useKnownIds: Boolean = true,
    ): String? {
        if (useKnownIds) LAUNCHER3_IDS.forEach { id ->
            val full = "$homePackage:id/$id"
            if (root.findAccessibilityNodeInfosByViewId(full).any { it.isVisibleToUser }) return full
        }
        return if (hasAppGrid(root, screenHeight, 0)) "app grid" else null
    }

    /** Pure rule, unit tested: does a scrollable collection look like an app drawer? */
    fun looksLikeAppGrid(rows: Int, cols: Int, height: Int, screenHeight: Int): Boolean =
        rows >= MIN_ROWS && cols >= MIN_COLS && height >= screenHeight * MIN_HEIGHT_FRACTION

    private fun hasAppGrid(node: AccessibilityNodeInfo?, screenHeight: Int, depth: Int): Boolean {
        if (node == null || depth > MAX_DEPTH || !node.isVisibleToUser) return false
        val info = node.collectionInfo
        if (node.isScrollable && info != null) {
            val bounds = Rect().also { node.getBoundsInScreen(it) }
            if (looksLikeAppGrid(info.rowCount, info.columnCount, bounds.height(), screenHeight)) {
                return true
            }
        }
        for (i in 0 until node.childCount) {
            if (hasAppGrid(node.getChild(i), screenHeight, depth + 1)) return true
        }
        return false
    }
}
