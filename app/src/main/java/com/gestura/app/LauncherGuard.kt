package com.gestura.app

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

    /**
     * Launchers where those names were verified to mean "drawer/recents is
     * open". Forks reuse the names with other meanings (Nova's `apps_view`
     * is a full-screen container that is visible on the home screen too), so
     * every other launcher relies on the generic app-grid rule instead.
     */
    private val VERIFIED_LAUNCHER3 = setOf(
        "com.google.android.apps.nexuslauncher", // Pixel Launcher, verified on Android 17
        "com.android.launcher3",                 // AOSP Launcher3, same source
    )

    /** Block reason returned by the launcher-independent app-drawer rule. */
    const val APP_GRID = "app grid"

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
        debug: ((String) -> Unit)? = null,
    ): String? {
        if (useKnownIds && homePackage in VERIFIED_LAUNCHER3) LAUNCHER3_IDS.forEach { id ->
            val full = "$homePackage:id/$id"
            // Some Launcher3 forks (Nova) keep a closed drawer in the tree, parked
            // off screen but still "visible to user", so also require it to
            // actually cover a large part of the screen. Drawer and recents are
            // full-screen panels when open.
            val nodes = root.findAccessibilityNodeInfosByViewId(full)
            if (debug != null) nodes.forEach { n ->
                val b = Rect().also { n.getBoundsInScreen(it) }
                debug("$id: bounds=$b visible=${n.isVisibleToUser} children=${n.childCount} " +
                    "visibleChildren=${(0 until n.childCount).count { n.getChild(it)?.isVisibleToUser == true }} " +
                    "class=${n.className} drawing=${n.drawingOrder} parentVisible=${n.parent?.isVisibleToUser}")
            }
            val open = nodes.any { node ->
                node.isVisibleToUser && onScreenHeight(node, screenHeight) >= screenHeight * MIN_HEIGHT_FRACTION
            }
            if (open) return full
        }
        return if (hasAppGrid(root, screenHeight, 0)) APP_GRID else null
    }

    /**
     * Launcher overlays that a tap *closes* (an open folder). Checked when the
     * first tap lands: a tap that closes a folder must not start a double tap.
     * Verified on the Pixel Launcher (Launcher3); other launchers fall back to
     * their own click/scroll events.
     */
    private val CLOSE_ON_TAP_IDS = listOf("folder_content")

    fun hasOverlayClosedByTap(root: AccessibilityNodeInfo, homePackage: String): Boolean =
        homePackage in VERIFIED_LAUNCHER3 && CLOSE_ON_TAP_IDS.any { id ->
            root.findAccessibilityNodeInfosByViewId("$homePackage:id/$id").any { it.isVisibleToUser }
        }

    /** Pure rule, unit tested: does a scrollable collection look like an app drawer? */
    fun looksLikeAppGrid(rows: Int, cols: Int, height: Int, screenHeight: Int): Boolean =
        rows >= MIN_ROWS && cols >= MIN_COLS && height >= screenHeight * MIN_HEIGHT_FRACTION

    /** How many pixels of the node's height are actually on screen. */
    private fun onScreenHeight(node: AccessibilityNodeInfo, screenHeight: Int): Int {
        val b = Rect().also { node.getBoundsInScreen(it) }
        return visibleSpan(b.top, b.bottom, screenHeight)
    }

    /** Pure rule, unit tested: length of [top, bottom) that falls inside [0, screen). */
    fun visibleSpan(top: Int, bottom: Int, screen: Int): Int =
        (minOf(bottom, screen) - maxOf(top, 0)).coerceAtLeast(0)

    private fun hasAppGrid(node: AccessibilityNodeInfo?, screenHeight: Int, depth: Int): Boolean {
        if (node == null || depth > MAX_DEPTH || !node.isVisibleToUser) return false
        val info = node.collectionInfo
        if (node.isScrollable && info != null) {
            if (looksLikeAppGrid(info.rowCount, info.columnCount, onScreenHeight(node, screenHeight), screenHeight)) {
                return true
            }
        }
        for (i in 0 until node.childCount) {
            if (hasAppGrid(node.getChild(i), screenHeight, depth + 1)) return true
        }
        return false
    }
}
