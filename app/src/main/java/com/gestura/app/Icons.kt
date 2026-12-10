package com.gestura.app

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Adjust
import androidx.compose.material.icons.rounded.AdsClick
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Circle
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NetworkCell
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PhonelinkLock
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SwipeLeft
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerticalSplit
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.WavingHand
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.ui.graphics.vector.ImageVector

/** Rounded Material icons, matching Pixel's system UI. */
val TapAction.icon: ImageVector
    get() = when (this) {
        TapAction.NONE -> Icons.Rounded.Block
        TapAction.LOCK -> Icons.Rounded.Lock
        TapAction.SCREENSHOT -> Icons.Rounded.Screenshot
        TapAction.NOTIFICATIONS -> Icons.Rounded.Notifications
        TapAction.QUICK_SETTINGS -> Icons.Rounded.Tune
        TapAction.RECENTS -> Icons.Rounded.ViewCarousel
        TapAction.HOME -> Icons.Rounded.Home
        TapAction.BACK -> Icons.AutoMirrored.Rounded.ArrowBack
        TapAction.SPLIT_SCREEN -> Icons.Rounded.VerticalSplit
        TapAction.POWER_MENU -> Icons.Rounded.PowerSettingsNew
        TapAction.SHORTCUTS_PANEL -> Icons.Rounded.Dashboard
        TapAction.FLASHLIGHT -> Icons.Rounded.FlashlightOn
        TapAction.CAMERA -> Icons.Rounded.PhotoCamera
        TapAction.ASSISTANT -> Icons.Rounded.Mic
        TapAction.OPEN_APP -> Icons.Rounded.Apps
        TapAction.PLAY_PAUSE -> Icons.Rounded.PlayArrow
        TapAction.NEXT_TRACK -> Icons.Rounded.SkipNext
        TapAction.PREVIOUS_TRACK -> Icons.Rounded.SkipPrevious
        TapAction.VOLUME_PANEL -> Icons.AutoMirrored.Rounded.VolumeUp
        TapAction.DO_NOT_DISTURB -> Icons.Rounded.DoNotDisturbOn
        TapAction.RING_VIBRATE -> Icons.Rounded.Vibration
        TapAction.AUTO_ROTATE -> Icons.Rounded.ScreenRotation
        TapAction.MUTE_MEDIA -> Icons.AutoMirrored.Rounded.VolumeOff
        TapAction.SILENT -> Icons.Rounded.NotificationsOff
        TapAction.KEEP_AWAKE -> Icons.Rounded.Coffee
        TapAction.AUTO_BRIGHTNESS -> Icons.Rounded.BrightnessAuto
        TapAction.BATTERY_SAVER -> Icons.Rounded.BatterySaver
        TapAction.WIFI -> Icons.Rounded.Wifi
        TapAction.BLUETOOTH -> Icons.Rounded.Bluetooth
        TapAction.INTERNET -> Icons.Rounded.NetworkCell
        TapAction.LOCATION -> Icons.Rounded.LocationOn
    }

val Feature.icon: ImageVector
    get() = when (this) {
        Feature.DOUBLE_TAP -> Icons.Rounded.AdsClick
        Feature.CHOP -> Icons.Rounded.Bolt
        Feature.TWIST -> Icons.Rounded.Autorenew
        Feature.BACK_TAP -> Icons.Rounded.TouchApp
        Feature.SHAKE -> Icons.Rounded.Waves
        Feature.FLIP -> Icons.Rounded.Flip
        Feature.PUT_AWAY -> Icons.Rounded.PhonelinkLock
        Feature.WAVE -> Icons.Rounded.WavingHand
        Feature.VOLUME -> Icons.AutoMirrored.Rounded.VolumeUp
        Feature.EDGE -> Icons.Rounded.SwipeLeft
        Feature.BUBBLE -> Icons.Rounded.Adjust
        Feature.PANEL -> Icons.Rounded.Dashboard
        Feature.BRIGHTNESS -> Icons.Rounded.BrightnessMedium
        Feature.ISLAND -> Icons.Rounded.Circle
        Feature.POCKET -> Icons.Rounded.Security
    }
