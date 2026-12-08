# Gesture ideas from other brands

A backlog of phone-maker gestures that Gestura could bring to every Android phone. Each one is checked against what an app can actually do on stock Android without root.

**Status (on the `gestures` branch, not yet in the Play build):** built: all of "Can do", hold a volume key, the edge panel (shortcuts panel), the floating button, wave to control music, slide for brightness and put away to lock. Edge handles can now be placed anywhere on either edge and resized on screen, and a plain swipe in goes back by default, so they no longer take away Android's back gesture. Still to do on a real phone: tune the chop, twist, back-tap and shake thresholds with recorded sensor data, and measure battery for the screen-off options before deciding their defaults.

**When:** after Gestura passes Google Play's Internal testing review, so new features don't complicate the first approval.

## Can do

| Gesture | From | How Gestura would do it | Costs and risks |
|---|---|---|---|
| **Chop-chop → flashlight** | Motorola | Accelerometer pattern; torch via `CameraManager` (already used for the triple-tap action, no camera permission) | Screen-off detection keeps the processor partly awake, roughly 1–3% battery a day. Offer screen-on only / always. |
| **Twist twice → camera** | Motorola | Gyroscope pattern; open the lock-screen-safe camera (`STILL_IMAGE_CAMERA_SECURE`). Accessibility services may start activities from the background. | Same battery trade-off. Must not trigger while walking or running. |
| **Flip face-down → Do Not Disturb** | Motorola (Flip for DND), Pixel (Flip to Shhh), Nothing (Flip to Glyph), Samsung (Easy mute) | Accelerometer: screen facing down and still for ~2 s | Needs Do Not Disturb access, which is another permission. Already built into Pixels. |
| **Back tap (double/triple tap the back)** | Apple (Back Tap), Pixel (Quick Tap), Xiaomi | Accelerometer and gyroscope spike pattern, with its own detector (not copied from other apps) | Hard to make reliable without false triggers. Screen-on only is realistic. Already built into Pixels (Quick Tap). |
| **Shake → action** | Apple (Shake to undo), various | Accelerometer shake pattern, mapped to any Gestura action | False triggers when running. Needs a sensitivity setting. |
| **Edge swipe → back, home, recents or an action** | Samsung (One Hand Operation+ in Good Lock) | Thin invisible strips on the screen edges, like the status-bar strip Gestura already has | Clashes with Android's own back gesture, so it should use only part of each edge (for example the upper third). Must not block app content. |
| **Pocket protection** | Samsung (Accidental touch protection) | Proximity sensor: ignore Gestura's own gestures while the phone is in a pocket or bag | Small and low-risk. Also makes Gestura itself more reliable. |
| **Floating shortcut button** | Apple (AssistiveTouch), Xiaomi (Quick Ball), Samsung (Assistant menu) | A small movable bubble (accessibility overlay) that opens a menu of Gestura actions | Must stay out of the way: snap to edges, fade when idle, hide in full-screen apps and games. Android's own Accessibility Menu overlaps, so keep it simple. |
| **Edge panel / side menu** | Samsung (Edge panels), Sony (Side Sense) | A thin handle on one edge; swipe or double-tap it to slide in a panel of favourite apps and actions | Same edge clash as the edge swipe. The panel is a full overlay, so test with TalkBack and keyboards. |
| **Wave or cover the phone → pause music** | Samsung (Easy mute: cover with palm), Motorola, LG | Proximity sensor covered and uncovered quickly; send play/pause with `AudioManager.dispatchMediaKeyEvent` (no permission) | Only listen while music is playing, so no battery cost otherwise. Silencing an alarm or call isn't possible this way. |
| **Slide along the status bar → brightness** | LineageOS, older Samsung and Xiaomi | The status-bar strip Gestura already has: a sideways drag changes brightness | Needs "Modify system settings" access (a special permission the user grants). Today a sideways drag passes through to the app, so it must stay optional. |
| **Flip face-down or pocket → lock** | Various lock apps; follows on from Flip to DND | Accelerometer face-down, or proximity covered for a few seconds, then the normal lock | Shares the sensor listener with Flip to DND and Pocket protection, so it adds no extra battery cost if those are on. |

## Can partly do

| Gesture | From | Limitation |
|---|---|---|
| **Long-press volume key → flashlight or camera** | Samsung, Motorola, OnePlus (side-key shortcuts) | Accessibility can watch key presses, but usually only while the screen is on. Key filtering is another capability for Play to review. |
| **Pick up to silence the ringer** | Motorola, Samsung | Needs phone-state permission, which gets extra Play scrutiny. |
| **Lift to wake** | Apple (Raise to Wake), Samsung, OnePlus | Possible only with an old, deprecated wake-lock flag that some phones ignore, at a battery cost. Pixels already have Lift to check phone. |
| **Tap the status bar → scroll to top** | Apple (iOS) | The status-bar strip is already there; Gestura would ask the app's list to scroll to the top (accessibility scroll actions) | Works in most normal apps, but not in many games, web pages and some newer apps. A single tap on the strip currently passes through, so this needs its own setting. |
| **Swipe the fingerprint sensor → notifications or an action** | Samsung, Motorola, Huawei, older Pixels | Android has an API for this (`FingerprintGestureController`) | Only works on phones whose sensor supports gestures, mostly ones with a rear sensor. Under-display sensors like the Pixel 11's usually don't. |
| **Pick up → vibrate for missed notifications** | Samsung (Smart alert) | Accelerometer pick-up plus a list of unread notifications | Needs notification access, a powerful permission that Play and users look at closely. |

## Not possible for an app

| Gesture | From | Why not |
|---|---|---|
| Double-tap to wake | Samsung, OnePlus, Xiaomi | The touchscreen sends nothing to apps while the screen is off. |
| Off-screen letters (O for camera, V for flashlight…) | OnePlus, Xiaomi | Same: no touch input reaches apps while the screen is off. |
| Three-finger swipe → screenshot | OnePlus, Xiaomi, Samsung | Apps can't see how many fingers touch the screen in other apps. |
| Palm swipe to capture, knuckle gestures | Samsung, Huawei | Same: apps can't see touches inside other apps. |
| Squeeze (Active Edge), Action Button, Alert Slider, Essential Key | Pixel, Apple, OnePlus, Nothing | Hardware that other phones don't have. |
| Reachability / one-handed mode | Apple, Samsung | Apps can't shrink or move the system display. |
| Glyph lights | Nothing | Hardware. |
| Double-press the side key → any app | Samsung, Motorola, OnePlus | Power/side key presses never reach apps. |
| Swipe down on the home screen → search or notifications | Apple (Spotlight), many launchers | Gestura only sees where a finger lands, not swipes. This belongs in the launcher (most already offer it). |
| Hand gestures above the camera, Smart stay | Huawei (Air gestures), Samsung | Would need the camera on all the time: battery and privacy cost too high. |
| Lift to ear to call a contact | Samsung (Direct call) | Needs reading the screen's contact plus call permissions. |

## More actions for every gesture

Apple's Back Tap is popular because of what it can run, not just the tap. Today Gestura's actions are lock, screenshot, flashlight, notifications, Quick Settings, recents and power menu. Easy additions:

- **Play/pause, next, previous track** (`dispatchMediaKeyEvent`, no permission)
- **Open the camera** (works from the lock screen too)
- **Open any app** or an app shortcut chosen by the user
- **Split screen** (`GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN`)
- **Assistant** (voice assist intent)
- **Ring / vibrate toggle** (Silent and Do Not Disturb need Do Not Disturb access)
- **Rotate lock toggle, brightness up/down** (need "Modify system settings")

## Rules for any gesture we add

- **Off by default**, each one its own switch, with a "screen on only / always" choice where battery matters.
- **Measure the battery** on a real phone before shipping, the same way as the tap detection (CPU share during use, nothing when idle).
- **Pure, unit-tested detector** for each motion pattern, like `TapSequenceDetector`.
- **Privacy unchanged:** no internet, nothing stored or sent. Update PRIVACY.md and the Play declaration for any new permission or sensor.
- **Skip gestures the phone already has built in** (for example, hide flip-to-silence on Pixels), or at least say so in the app.
