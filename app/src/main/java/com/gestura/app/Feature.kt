package com.gestura.app

import androidx.annotation.StringRes
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/** One gesture row on the home screen, and its own settings page. */
enum class Feature(
    val onKey: String,
    val section: Section,
    @StringRes val title: Int,
    @StringRes val desc: Int,
    @StringRes val how: Int,
    /** Has a live "Try it" card. */
    val testable: Boolean = false,
) {
    /** Double- and triple-tap. Its switch turns the three places it works on or off together. */
    DOUBLE_TAP("", Section.TAPS, R.string.double_tap_title, R.string.double_tap_desc, R.string.double_tap_how),
    CHOP(GesturePrefs.CHOP_ON, Section.MOTION, R.string.chop_title, R.string.chop_desc, R.string.chop_how, testable = true),
    TWIST(GesturePrefs.TWIST_ON, Section.MOTION, R.string.twist_title, R.string.twist_desc, R.string.twist_how, testable = true),
    BACK_TAP(GesturePrefs.BACK_TAP_ON, Section.MOTION, R.string.back_tap_title, R.string.back_tap_desc, R.string.back_tap_how, testable = true),
    SHAKE(GesturePrefs.SHAKE_ON, Section.MOTION, R.string.shake_title, R.string.shake_desc, R.string.shake_how, testable = true),
    FLIP(GesturePrefs.FLIP_ON, Section.MOTION, R.string.flip_title, R.string.flip_desc, R.string.flip_how, testable = true),
    PUT_AWAY(GesturePrefs.PUT_AWAY_ON, Section.MOTION, R.string.put_away_title, R.string.put_away_desc, R.string.put_away_how),
    EDGE(GesturePrefs.EDGE_ON, Section.TOUCH, R.string.edge_title, R.string.edge_desc, R.string.edge_how),
    BUBBLE(GesturePrefs.BUBBLE_ON, Section.TOUCH, R.string.bubble_title, R.string.bubble_desc, R.string.bubble_how),
    BRIGHTNESS(GesturePrefs.BRIGHTNESS_ON, Section.TOUCH, R.string.brightness_title, R.string.brightness_desc, R.string.brightness_how),
    ISLAND(GesturePrefs.ISLAND_ON, Section.TOUCH, R.string.island_title, R.string.island_desc, R.string.island_how),
    PANEL("", Section.TOUCH, R.string.panel_title, R.string.panel_desc, R.string.panel_how),
    VOLUME(GesturePrefs.VOLUME_ON, Section.BUTTONS, R.string.volume_title, R.string.volume_desc, R.string.volume_how),
    WAVE(GesturePrefs.WAVE_ON, Section.BUTTONS, R.string.wave_title, R.string.wave_desc, R.string.wave_how, testable = true),
    POCKET(GesturePrefs.POCKET_GUARD, Section.SETTINGS, R.string.pocket_title, R.string.pocket_desc, R.string.pocket_desc);

    enum class Section(@StringRes val title: Int) {
        TAPS(R.string.gestures_section_taps),
        MOTION(R.string.gestures_section_motion),
        TOUCH(R.string.gestures_section_touch),
        BUTTONS(R.string.gestures_section_buttons),
        SETTINGS(R.string.gestures_section_settings),
    }

    /** Has its own on/off switch (the panel is opened by other gestures instead). */
    val hasSwitch: Boolean get() = onKey.isNotEmpty() || this == DOUBLE_TAP

    /** Counts towards "N gestures on" (pocket protection is a safety setting, not a gesture). */
    val isGesture: Boolean get() = onKey.isNotEmpty() && this != POCKET
}

/**
 * Live link between a gesture page and the service: while a page is open, the
 * service runs that gesture's detector even if it is off, and reports what it
 * notices here instead of running the action.
 */
object GestureLab {

    /** A detection, or a near miss with how strong the movement was (1.0 = just enough). */
    data class Event(val feature: Feature, val hit: Boolean, val strength: Float, val at: Long)

    private val _testing = MutableStateFlow<Feature?>(null)
    val testing: StateFlow<Feature?> = _testing.asStateFlow()

    private val _events = MutableSharedFlow<Event>(extraBufferCapacity = 16)
    val events: SharedFlow<Event> = _events.asSharedFlow()

    fun startTesting(feature: Feature) {
        _testing.value = feature
    }

    fun stopTesting(feature: Feature) {
        if (_testing.value == feature) _testing.value = null
    }

    fun report(feature: Feature, hit: Boolean, strength: Float) {
        _events.tryEmit(Event(feature, hit, strength, System.currentTimeMillis()))
    }
}
