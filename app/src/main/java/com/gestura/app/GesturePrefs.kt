package com.gestura.app

import android.content.Context
import android.content.SharedPreferences
import com.gestura.app.island.Fit
import com.gestura.app.island.IslandSize

/** Something a gesture can be set to do; stored as an [ActionChoice] under [key]. */
data class Slot(val key: String, val default: ActionChoice)

/** Gestures that can be told apart on one edge handle. */
enum class EdgeMove { SWIPE_IN, SWIPE_IN_UP, SWIPE_IN_DOWN, SWIPE_IN_HOLD, SLIDE_UP, SLIDE_DOWN, DOUBLE_TAP }

enum class Side { LEFT, RIGHT }

/** How visible the edge handles are. */
enum class HandleStyle { HIDDEN, SUBTLE, VISIBLE }

/** What flipping the phone face-down turns on. */
enum class FlipMode { DND, PRIORITY_ALARMS, VIBRATE }

/**
 * Settings for the extra gestures (motion, sensors, buttons, edge handles,
 * floating button, shortcuts panel, status-bar brightness). All live in the
 * backed-up settings file next to the double-tap settings.
 */
object GesturePrefs {

    // ---- on/off -------------------------------------------------------------------

    const val CHOP_ON = "chop_on"
    const val TWIST_ON = "twist_on"
    const val BACK_TAP_ON = "back_tap_on"
    const val SHAKE_ON = "shake_on"
    const val FLIP_ON = "flip_on"
    const val PUT_AWAY_ON = "put_away_on"
    const val WAVE_ON = "wave_on"
    const val VOLUME_ON = "volume_on"
    const val EDGE_ON = "edge_on"
    const val BUBBLE_ON = "bubble_on"
    const val BRIGHTNESS_ON = "brightness_slide_on"
    const val POCKET_GUARD = "pocket_guard"

    // ---- sensitivity (0–100) and timing ------------------------------------------

    const val CHOP_SENS = "chop_sens"
    const val TWIST_SENS = "twist_sens"
    const val BACK_TAP_SENS = "back_tap_sens"
    const val SHAKE_SENS = "shake_sens"
    const val CHOP_SCREEN_OFF = "chop_screen_off"
    const val TWIST_SCREEN_OFF = "twist_screen_off"
    const val MOTION_LOCK_SCREEN = "motion_lock_screen"

    const val FLIP_MODE = "flip_mode"
    const val FLIP_HOLD_MS = "flip_hold_ms"

    const val PUT_AWAY_FACE_DOWN = "put_away_face_down"
    const val PUT_AWAY_POCKET = "put_away_pocket"
    const val PUT_AWAY_DELAY_MS = "put_away_delay_ms"

    const val WAVE_MEDIA_ONLY = "wave_media_only"

    const val VOLUME_HOLD_MS = "volume_hold_ms"
    const val VOLUME_LOCK_SCREEN = "volume_lock_screen"

    const val EDGE_LEFT = "edge_left_on"
    const val EDGE_RIGHT = "edge_right_on"
    /** Where each side's handle sits: centre in thousandths of the screen height, and length. */
    fun edgePosition(side: Side) = "edge_${side.name.lowercase()}_position"
    fun edgeLength(side: Side) = "edge_${side.name.lowercase()}_length_dp"
    const val EDGE_WIDTH_DP = "edge_width_dp"
    const val EDGE_STYLE = "edge_style"
    const val EDGE_HIDE_FULLSCREEN = "edge_hide_fullscreen"
    const val EDGE_HIDE_KEYBOARD = "edge_hide_keyboard"

    const val BUBBLE_SIZE_DP = "bubble_size_dp"
    const val BUBBLE_IDLE_ALPHA = "bubble_idle_alpha"
    const val BUBBLE_HIDE_FULLSCREEN = "bubble_hide_fullscreen"
    const val BUBBLE_HIDE_KEYBOARD = "bubble_hide_keyboard"
    const val BUBBLE_LOCK_SCREEN = "bubble_lock_screen"
    const val BUBBLE_SIDE = "bubble_side"
    const val BUBBLE_Y = "bubble_y"

    const val PANEL_ITEMS = "panel_items"
    const val PANEL_COLUMNS = "panel_columns"
    const val PANEL_LABELS = "panel_labels"
    const val PANEL_BLUR = "panel_blur"
    const val PANEL_RECENTS = "panel_recents"

    const val BRIGHTNESS_ADAPTIVE_OFF = "brightness_adaptive_off"
    const val BRIGHTNESS_SPEED = "brightness_speed"

    const val TORCH_LEVEL = "torch_level"
    const val TORCH_AUTO_OFF_MIN = "torch_auto_off_min"

    const val ISLAND_ON = "island_on"
    const val ISLAND_LOCK_SCREEN = "island_lock_screen"
    const val ISLAND_ACTIONS = "island_actions"
    const val ISLAND_HAPTICS = "island_haptics"
    const val ISLAND_SIZE = "island_size"
    const val ISLAND_FIT_X = "island_fit_x"
    const val ISLAND_FIT_Y = "island_fit_y"
    const val ISLAND_FIT_GROW = "island_fit_grow"
    const val ISLAND_COLLAPSE_S = "island_collapse_s"
    const val ISLAND_EV_CHARGING = "island_ev_charging"
    const val ISLAND_EV_BATTERY = "island_ev_battery"
    const val ISLAND_EV_HEADPHONES = "island_ev_headphones"
    const val ISLAND_EV_RINGER = "island_ev_ringer"
    const val ISLAND_EV_DND = "island_ev_dnd"
    const val ISLAND_EV_TORCH = "island_ev_torch"
    /** Off by default: Pixel already animates the unlock itself. */
    const val ISLAND_EV_UNLOCK = "island_ev_unlock"
    const val ISLAND_EV_AIRPLANE = "island_ev_airplane"
    const val ISLAND_EV_VPN = "island_ev_vpn"
    const val ISLAND_EV_ROTATE = "island_ev_rotate"
    const val ISLAND_EV_DARK = "island_ev_dark"
    /** Off by default: busy places connect and drop Wi-Fi often. */
    const val ISLAND_EV_WIFI = "island_ev_wifi"
    /** Off by default: adaptive brightness flips whenever the brightness slide is used. */
    const val ISLAND_EV_BRIGHTNESS = "island_ev_brightness"
    /** Off by default: needs the Nearby devices permission. */
    const val ISLAND_EV_BLUETOOTH = "island_ev_bluetooth"
    /** Off by default: phones that charge from a laptop would announce it every time. */
    const val ISLAND_EV_USB = "island_ev_usb"
    /** Off by default: takes over the volume keys (media volume, no Android panel). */
    const val ISLAND_VOLUME = "island_volume"
    /** Off by default: typing goes through a Gestura window. */
    const val ISLAND_REPLY = "island_reply"
    /** The app widget shown in the island (an id under IslandWidget.HOST_ID); -1 for none. */
    const val ISLAND_WIDGET_ID = "island_widget_id"
    // Live activities read from notifications and media sessions (need notification access).
    const val ISLAND_LIVE_MEDIA = "island_live_media"
    const val ISLAND_LIVE_CALLS = "island_live_calls"
    const val ISLAND_LIVE_TIMERS = "island_live_timers"
    const val ISLAND_LIVE_NAV = "island_live_nav"
    const val ISLAND_LIVE_UPDATES = "island_live_updates"
    const val ISLAND_PEEKS = "island_peeks"
    /** On (default): every notification peeks. Off: only ones that don't already pop up on their own. */
    const val ISLAND_PEEK_ALL = "island_peek_all"
    /** String set of package names that never peek. */
    const val ISLAND_PEEK_EXCLUDED = "island_peek_excluded"
    const val ISLAND_MEDIA_TIMEOUT_S = "island_media_timeout_s"
    const val ISLAND_KEEP_CHARGING = "island_keep_charging"

    // ---- action slots -----------------------------------------------------------------

    val CHOP = Slot("chop_action", ActionChoice.of(TapAction.FLASHLIGHT))
    val TWIST = Slot("twist_action", ActionChoice.of(TapAction.CAMERA))
    val BACK_TAP_DOUBLE = Slot("back_tap_2_action", ActionChoice.of(TapAction.SCREENSHOT))
    val BACK_TAP_TRIPLE = Slot("back_tap_3_action", ActionChoice.NONE)
    val SHAKE = Slot("shake_action", ActionChoice.of(TapAction.NEXT_TRACK))
    val WAVE = Slot("wave_action", ActionChoice.of(TapAction.PLAY_PAUSE))
    val WAVE_TWICE = Slot("wave_twice_action", ActionChoice.of(TapAction.NEXT_TRACK))
    val COVER_HOLD = Slot("cover_hold_action", ActionChoice.NONE)
    val VOLUME_UP_HOLD = Slot("volume_up_hold_action", ActionChoice.of(TapAction.FLASHLIGHT))
    val VOLUME_DOWN_HOLD = Slot("volume_down_hold_action", ActionChoice.NONE)
    val BUBBLE_TAP = Slot("bubble_tap_action", ActionChoice.of(TapAction.SHORTCUTS_PANEL))
    val BUBBLE_DOUBLE = Slot("bubble_double_action", ActionChoice.of(TapAction.LOCK))
    val BUBBLE_LONG = Slot("bubble_long_action", ActionChoice.NONE)

    fun edge(side: Side, move: EdgeMove): Slot = Slot(
        "edge_${side.name.lowercase()}_${move.name.lowercase()}",
        when (move) {
            // A plain swipe in stays Back, so the handle never takes Android's back gesture away.
            EdgeMove.SWIPE_IN -> ActionChoice.of(TapAction.BACK)
            EdgeMove.SWIPE_IN_UP -> ActionChoice.of(TapAction.HOME)
            EdgeMove.SWIPE_IN_DOWN -> ActionChoice.of(TapAction.NOTIFICATIONS)
            EdgeMove.SWIPE_IN_HOLD -> ActionChoice.of(TapAction.SHORTCUTS_PANEL)
            else -> ActionChoice.NONE
        },
    )

    /** Every key in this file, so a settings change can be routed to the service. */
    fun isGestureKey(key: String?): Boolean = key != null && (
        key.startsWith("chop_") || key.startsWith("twist_") || key.startsWith("back_tap_") ||
            key.startsWith("shake_") || key.startsWith("flip_") || key.startsWith("put_away_") ||
            key.startsWith("wave_") || key.startsWith("cover_") || key.startsWith("volume_") ||
            key.startsWith("edge_") || key.startsWith("bubble_") || key.startsWith("panel_") ||
            key.startsWith("brightness_") || key.startsWith("torch_") || key.startsWith("island_") || key == POCKET_GUARD ||
            key == MOTION_LOCK_SCREEN
        )

    // ---- defaults & ranges ---------------------------------------------------------

    const val DEFAULT_SENS = 50
    const val DEFAULT_FLIP_HOLD_MS = 1500
    const val DEFAULT_PUT_AWAY_DELAY_MS = 2000
    const val DEFAULT_VOLUME_HOLD_MS = 500
    const val DEFAULT_EDGE_POSITION = 400
    const val DEFAULT_EDGE_LENGTH_DP = 160
    const val DEFAULT_EDGE_WIDTH_DP = 16
    const val DEFAULT_BUBBLE_SIZE_DP = 56
    const val DEFAULT_BUBBLE_IDLE_ALPHA = 45
    const val DEFAULT_PANEL_COLUMNS = 4
    const val DEFAULT_BRIGHTNESS_SPEED = 100

    /** Android lets an app keep the back gesture off at most this much of each edge. */
    const val MAX_EXCLUSION_DP = 200

    val DEFAULT_PANEL_ITEMS = listOf(
        PanelItem.Action(TapAction.WIFI),
        PanelItem.Action(TapAction.BLUETOOTH),
        PanelItem.Action(TapAction.FLASHLIGHT),
        PanelItem.Action(TapAction.CAMERA),
        PanelItem.Action(TapAction.SCREENSHOT),
        PanelItem.Action(TapAction.DO_NOT_DISTURB),
        PanelItem.Action(TapAction.RING_VIBRATE),
        PanelItem.Action(TapAction.KEEP_AWAKE),
        PanelItem.Action(TapAction.SPLIT_SCREEN),
        PanelItem.Action(TapAction.PLAY_PAUSE),
        PanelItem.Action(TapAction.LOCK),
    )

    // ---- reading ---------------------------------------------------------------------

    private fun p(context: Context): SharedPreferences = Prefs.of(context)

    fun on(context: Context, key: String): Boolean = p(context).getBoolean(key, defaultOn(key))

    fun defaultOn(key: String): Boolean = when (key) {
        POCKET_GUARD, EDGE_RIGHT, EDGE_HIDE_FULLSCREEN, EDGE_HIDE_KEYBOARD,
        BUBBLE_HIDE_FULLSCREEN, BUBBLE_HIDE_KEYBOARD, PANEL_LABELS, PANEL_BLUR,
        PUT_AWAY_FACE_DOWN, PUT_AWAY_POCKET, WAVE_MEDIA_ONLY, VOLUME_LOCK_SCREEN,
        BRIGHTNESS_ADAPTIVE_OFF, MOTION_LOCK_SCREEN,
        ISLAND_LOCK_SCREEN, ISLAND_ACTIONS, ISLAND_HAPTICS,
        ISLAND_EV_CHARGING, ISLAND_EV_BATTERY, ISLAND_EV_HEADPHONES,
        ISLAND_EV_RINGER, ISLAND_EV_DND, ISLAND_EV_TORCH,
        ISLAND_LIVE_MEDIA, ISLAND_LIVE_CALLS, ISLAND_LIVE_TIMERS, ISLAND_LIVE_NAV, ISLAND_LIVE_UPDATES,
        ISLAND_PEEKS, ISLAND_PEEK_ALL, ISLAND_KEEP_CHARGING,
        ISLAND_EV_AIRPLANE, ISLAND_EV_VPN, ISLAND_EV_ROTATE, ISLAND_EV_DARK -> true
        else -> false
    }

    fun int(context: Context, key: String): Int = p(context).getInt(key, defaultInt(key))

    fun defaultInt(key: String): Int = when (key) {
        ISLAND_WIDGET_ID -> -1
        CHOP_SENS, TWIST_SENS, BACK_TAP_SENS, SHAKE_SENS -> DEFAULT_SENS
        FLIP_HOLD_MS -> DEFAULT_FLIP_HOLD_MS
        PUT_AWAY_DELAY_MS -> DEFAULT_PUT_AWAY_DELAY_MS
        VOLUME_HOLD_MS -> DEFAULT_VOLUME_HOLD_MS
        edgePosition(Side.LEFT), edgePosition(Side.RIGHT) -> DEFAULT_EDGE_POSITION
        edgeLength(Side.LEFT), edgeLength(Side.RIGHT) -> DEFAULT_EDGE_LENGTH_DP
        EDGE_WIDTH_DP -> DEFAULT_EDGE_WIDTH_DP
        BUBBLE_SIZE_DP -> DEFAULT_BUBBLE_SIZE_DP
        BUBBLE_IDLE_ALPHA -> DEFAULT_BUBBLE_IDLE_ALPHA
        PANEL_COLUMNS -> DEFAULT_PANEL_COLUMNS
        BRIGHTNESS_SPEED -> DEFAULT_BRIGHTNESS_SPEED
        TORCH_LEVEL -> 100
        TORCH_AUTO_OFF_MIN -> 0
        ISLAND_COLLAPSE_S -> 6
        ISLAND_MEDIA_TIMEOUT_S -> 30
        else -> 0
    }

    fun action(context: Context, slot: Slot): ActionChoice =
        ActionChoice.decode(p(context).getString(slot.key, null), slot.default)

    fun setAction(context: Context, slot: Slot, choice: ActionChoice) {
        p(context).edit().putString(slot.key, choice.encode()).apply()
    }

    fun flipMode(context: Context): FlipMode =
        FlipMode.entries.firstOrNull { it.name == p(context).getString(FLIP_MODE, null) } ?: FlipMode.DND

    fun edgeStyle(context: Context): HandleStyle =
        HandleStyle.entries.firstOrNull { it.name == p(context).getString(EDGE_STYLE, null) } ?: HandleStyle.SUBTLE

    fun islandSize(context: Context): IslandSize =
        IslandSize.entries.firstOrNull { it.name == p(context).getString(ISLAND_SIZE, null) } ?: IslandSize.MEDIUM

    fun islandFit(context: Context): Fit =
        Fit(int(context, ISLAND_FIT_X), int(context, ISLAND_FIT_Y), int(context, ISLAND_FIT_GROW))

    fun islandPeekExcluded(context: Context): Set<String> =
        p(context).getStringSet(ISLAND_PEEK_EXCLUDED, null)?.toSet() ?: emptySet()

    fun setIslandPeekExcluded(context: Context, pkgs: Set<String>) {
        p(context).edit().putStringSet(ISLAND_PEEK_EXCLUDED, pkgs).apply()
    }

    fun panelItems(context: Context): List<PanelItem> {
        val raw = p(context).getString(PANEL_ITEMS, null) ?: return DEFAULT_PANEL_ITEMS
        return PanelItem.decodeList(raw)
    }

    fun setPanelItems(context: Context, items: List<PanelItem>) {
        p(context).edit().putString(PANEL_ITEMS, PanelItem.encodeList(items)).apply()
    }

    /** Is any motion/sensor gesture on? (They share the pocket check and sensor plumbing.) */
    fun anyMotion(context: Context): Boolean =
        listOf(CHOP_ON, TWIST_ON, BACK_TAP_ON, SHAKE_ON, FLIP_ON, PUT_AWAY_ON, WAVE_ON).any { on(context, it) }
}

/** One entry in the shortcuts panel: an app or a Gestura action. */
sealed interface PanelItem {
    data class Action(val action: TapAction) : PanelItem
    data class App(val packageName: String) : PanelItem

    fun encode(): String = when (this) {
        is Action -> "a:${action.name}"
        is App -> "p:$packageName"
    }

    companion object {
        fun decode(value: String): PanelItem? = when {
            value.startsWith("a:") ->
                TapAction.entries.firstOrNull { it.name == value.drop(2) }
                    ?.takeIf { it != TapAction.NONE && it != TapAction.OPEN_APP && it != TapAction.SHORTCUTS_PANEL }
                    ?.let { Action(it) }
            value.startsWith("p:") && value.length > 2 -> App(value.drop(2))
            else -> null
        }

        fun encodeList(items: List<PanelItem>): String = items.joinToString("|") { it.encode() }

        fun decodeList(raw: String): List<PanelItem> =
            if (raw.isEmpty()) emptyList() else raw.split('|').mapNotNull(::decode).distinct()
    }
}
