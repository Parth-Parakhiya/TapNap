# Gesture ideas from other brands

A backlog of phone-maker gestures that TapNap could bring to every Android phone. Each one is checked against what an app can actually do on stock Android without root. Nothing here is built yet.

**When:** after TapNap passes Google Play's Internal testing review, so new features don't complicate the first approval.

## Can do

| Gesture | From | How TapNap would do it | Costs and risks |
|---|---|---|---|
| **Chop-chop → flashlight** | Motorola | Accelerometer pattern; torch via `CameraManager` (already used for the triple-tap action, no camera permission) | Screen-off detection keeps the processor partly awake, roughly 1–3% battery a day. Offer screen-on only / always. |
| **Twist twice → camera** | Motorola | Gyroscope pattern; open the lock-screen-safe camera (`STILL_IMAGE_CAMERA_SECURE`). Accessibility services may start activities from the background. | Same battery trade-off. Must not trigger while walking or running. |
| **Flip face-down → Do Not Disturb** | Motorola (Flip for DND), Pixel (Flip to Shhh), Nothing (Flip to Glyph), Samsung (Easy mute) | Accelerometer: screen facing down and still for ~2 s | Needs Do Not Disturb access, which is another permission. Already built into Pixels. |
| **Back tap (double/triple tap the back)** | Apple (Back Tap), Pixel (Quick Tap), Xiaomi | Accelerometer and gyroscope spike pattern, with its own detector (not copied from other apps) | Hard to make reliable without false triggers. Screen-on only is realistic. Already built into Pixels (Quick Tap). |
| **Shake → action** | Apple (Shake to undo), various | Accelerometer shake pattern, mapped to any TapNap action | False triggers when running. Needs a sensitivity setting. |
| **Edge swipe → back, home, recents or an action** | Samsung (One Hand Operation+ in Good Lock) | Thin invisible strips on the screen edges, like the status-bar strip TapNap already has | Clashes with Android's own back gesture, so it should use only part of each edge (for example the upper third). Must not block app content. |
| **Pocket protection** | Samsung (Accidental touch protection) | Proximity sensor: ignore TapNap's own gestures while the phone is in a pocket or bag | Small and low-risk. Also makes TapNap itself more reliable. |

## Can partly do

| Gesture | From | Limitation |
|---|---|---|
| **Long-press volume key → flashlight or camera** | Samsung, Motorola, OnePlus (side-key shortcuts) | Accessibility can watch key presses, but usually only while the screen is on. Key filtering is another capability for Play to review. |
| **Pick up to silence the ringer** | Motorola, Samsung | Needs phone-state permission, which gets extra Play scrutiny. |
| **Lift to wake** | Apple (Raise to Wake), Samsung, OnePlus | Possible only with an old, deprecated wake-lock flag that some phones ignore, at a battery cost. Pixels already have Lift to check phone. |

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

## Rules for any gesture we add

- **Off by default**, each one its own switch, with a "screen on only / always" choice where battery matters.
- **Measure the battery** on a real phone before shipping, the same way as the tap detection (CPU share during use, nothing when idle).
- **Pure, unit-tested detector** for each motion pattern, like `TapSequenceDetector`.
- **Privacy unchanged:** no internet, nothing stored or sent. Update PRIVACY.md and the Play declaration for any new permission or sensor.
- **Skip gestures the phone already has built in** (for example, hide flip-to-silence on Pixels), or at least say so in the app.
