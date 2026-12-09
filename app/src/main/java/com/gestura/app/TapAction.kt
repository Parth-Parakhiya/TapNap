package com.gestura.app

import androidx.annotation.StringRes

/** What a gesture does. Stored by name, so entries can be reordered but never renamed. */
enum class TapAction(
    @StringRes val label: Int,
    val group: Group,
    /** Still useful with the display off (motion gestures can run then). */
    val worksScreenOff: Boolean = false,
    /** Switches something on or off; the shortcuts panel flips it in place and shows its state. */
    val isToggle: Boolean = false,
    /**
     * Something apps may not switch themselves (Wi-Fi, Bluetooth…): the shortcuts panel shows
     * its state beside the toggles, and running it opens Android's own controls for it.
     */
    val opensControls: Boolean = false,
    val needs: Needs = Needs.NOTHING,
    /** Shorter name for a shortcuts-panel tile, like a Quick Settings tile; 0 = same as [label]. */
    @StringRes private val tile: Int = 0,
) {
    NONE(R.string.action_none, Group.NONE, worksScreenOff = true),

    LOCK(R.string.action_lock, Group.SYSTEM, tile = R.string.tile_lock),
    SCREENSHOT(R.string.action_screenshot, Group.SYSTEM, tile = R.string.tile_screenshot),
    NOTIFICATIONS(R.string.action_notifications, Group.SYSTEM, tile = R.string.tile_notifications),
    QUICK_SETTINGS(R.string.action_quick_settings, Group.SYSTEM, tile = R.string.tile_quick_settings),
    RECENTS(R.string.action_recents, Group.SYSTEM, tile = R.string.tile_recents),
    HOME(R.string.action_home, Group.SYSTEM, tile = R.string.tile_home),
    BACK(R.string.action_back, Group.SYSTEM),
    SPLIT_SCREEN(R.string.action_split_screen, Group.SYSTEM),
    POWER_MENU(R.string.action_power_menu, Group.SYSTEM),
    SHORTCUTS_PANEL(R.string.action_shortcuts_panel, Group.SYSTEM),

    FLASHLIGHT(R.string.action_flashlight, Group.TOOLS, worksScreenOff = true, isToggle = true, tile = R.string.tile_flashlight),
    CAMERA(R.string.action_camera, Group.TOOLS, worksScreenOff = true, tile = R.string.tile_camera),
    ASSISTANT(R.string.action_assistant, Group.TOOLS),
    OPEN_APP(R.string.action_open_app, Group.TOOLS),

    PLAY_PAUSE(R.string.action_play_pause, Group.MEDIA, worksScreenOff = true, tile = R.string.tile_play_pause),
    MUTE_MEDIA(R.string.action_mute_media, Group.MEDIA, worksScreenOff = true, isToggle = true, tile = R.string.tile_mute_media),
    NEXT_TRACK(R.string.action_next_track, Group.MEDIA, worksScreenOff = true, tile = R.string.tile_next),
    PREVIOUS_TRACK(R.string.action_previous_track, Group.MEDIA, worksScreenOff = true, tile = R.string.tile_previous),
    VOLUME_PANEL(R.string.action_volume_panel, Group.MEDIA, tile = R.string.tile_volume),

    DO_NOT_DISTURB(R.string.action_dnd, Group.SETTINGS, worksScreenOff = true, isToggle = true, needs = Needs.DND_ACCESS, tile = R.string.tile_dnd),
    RING_VIBRATE(R.string.action_ring_vibrate, Group.SETTINGS, worksScreenOff = true, isToggle = true, tile = R.string.tile_vibrate),
    AUTO_ROTATE(R.string.action_auto_rotate, Group.SETTINGS, isToggle = true, needs = Needs.WRITE_SETTINGS, tile = R.string.tile_auto_rotate),
    SILENT(R.string.action_silent, Group.SETTINGS, worksScreenOff = true, isToggle = true, needs = Needs.DND_ACCESS, tile = R.string.tile_silent),
    KEEP_AWAKE(R.string.action_keep_awake, Group.SETTINGS, isToggle = true, tile = R.string.tile_keep_awake),
    AUTO_BRIGHTNESS(R.string.action_auto_brightness, Group.SETTINGS, isToggle = true, needs = Needs.WRITE_SETTINGS, tile = R.string.tile_auto_brightness),
    BATTERY_SAVER(R.string.action_battery_saver, Group.SETTINGS, opensControls = true),

    WIFI(R.string.action_wifi, Group.CONNECTIONS, opensControls = true),
    BLUETOOTH(R.string.action_bluetooth, Group.CONNECTIONS, opensControls = true),
    INTERNET(R.string.action_internet, Group.CONNECTIONS, opensControls = true, tile = R.string.tile_internet),
    LOCATION(R.string.action_location, Group.CONNECTIONS, opensControls = true);

    /** Shown as a state pill in the shortcuts panel (with the toggles), not as an icon tile. */
    val isPill: Boolean get() = isToggle || opensControls

    /** Name for a shortcuts-panel tile. */
    @get:StringRes
    val tileLabel: Int get() = if (tile != 0) tile else label

    enum class Group(@StringRes val label: Int) {
        NONE(R.string.action_none),
        SYSTEM(R.string.action_group_system),
        TOOLS(R.string.action_group_tools),
        MEDIA(R.string.action_group_media),
        SETTINGS(R.string.action_group_settings),
        CONNECTIONS(R.string.action_group_connections),
    }

    /** Special access the user must grant in Android settings first. */
    enum class Needs { NOTHING, DND_ACCESS, WRITE_SETTINGS }

    companion object {
        fun from(name: String?, default: TapAction): TapAction =
            entries.firstOrNull { it.name == name } ?: default
    }
}

/** An action plus, for [TapAction.OPEN_APP], which app. Stored as "NAME" or "OPEN_APP:package". */
data class ActionChoice(val action: TapAction, val app: String? = null) {

    val isNone: Boolean get() = action == TapAction.NONE || (action == TapAction.OPEN_APP && app == null)

    fun encode(): String = if (action == TapAction.OPEN_APP && app != null) "${action.name}:$app" else action.name

    companion object {
        val NONE = ActionChoice(TapAction.NONE)

        fun of(action: TapAction) = ActionChoice(action)

        fun decode(value: String?, default: ActionChoice): ActionChoice {
            if (value.isNullOrEmpty()) return default
            val name = value.substringBefore(':')
            val action = TapAction.entries.firstOrNull { it.name == name } ?: return default
            val app = value.substringAfter(':', "").takeIf { it.isNotEmpty() }
            return if (action == TapAction.OPEN_APP) {
                if (app == null) default else ActionChoice(action, app)
            } else {
                ActionChoice(action)
            }
        }
    }
}
