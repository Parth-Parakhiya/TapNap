# Gestura Privacy Policy

_Last updated: 8 December 2026_

Gestura is an Android app that lets you double-tap your home screen to lock your phone, and double-tap your lock screen to turn the display off. It also has optional extra gestures, such as chop for the flashlight, back tap, edge swipes and a floating button.

## The short version

Gestura does not collect, sell or share any personal data, and it has no internet access. Nothing it sees leaves your phone. The only thing it can remember about how you use your phone is the optional list of recent apps described below, which stays on the phone.

## Accessibility Service

Gestura uses Android's Accessibility Service API. This is the only way Android lets an app detect taps on the home screen and lock the phone. With this permission, Gestura:

- checks which kind of screen is in front: the home screen, the lock screen or another app;
- notices when a finger touches the screen. It does not learn where the touch landed;
- checks whether a touch was a tap, or a swipe or button press, using the system's click and scroll events;
- checks whether specific system screens are open, such as the app drawer, recent apps, notification shade or PIN entry, so it doesn't act there;
- runs the action you chose, such as locking the screen, taking a screenshot or switching the flashlight.

**Only if you turn on the optional status-bar double-tap**, Gestura also:

- checks which app is in front (its package name), so it can skip games and apps you exclude;
- places an invisible strip over the status bar while an app is open, and passes single taps on it through to the app underneath.

**Only if you turn on edge gestures, the floating button or the shortcuts panel**, Gestura also checks which app is in front, for the same reason: to hide them in apps you exclude. It shows its handles, button and panel on top of other apps. If you choose "Open an app" as an action, or add apps to the shortcuts panel, Gestura lists your installed apps so you can pick one.

**Only if you turn on the island** (it's off until you do), Gestura draws a small black shape around the camera at the top of the screen and listens for a few system events so it can show them there: charging and battery level (including charging power, voltage and temperature while the charging card is open), headphones connecting or disconnecting (with the device's name), ring, vibrate or silent, Do Not Disturb, the flashlight, unlocking, airplane mode, Wi-Fi and VPN connecting or dropping (not which network), auto-rotate, adaptive brightness and dark theme. These are used only at that moment to draw the alert. They are never stored, logged or sent anywhere. The island also checks which app is in front, to hide in fullscreen apps and apps you exclude, and so it doesn't show a notification from the app you're already using.

**Only if you also give the island notification access** (Android asks you in its own settings), Gestura reads your notifications and media sessions on the phone to show music (title, artist, album art and playback controls), calls, timers, the stopwatch and recorder, navigation, live progress updates, and short previews of new notifications with their buttons. Notification text and pictures are held in memory only while the island shows them, never written to storage, logged or sent anywhere. Swiping a preview away clears that notification, just as it would in the notification shade. Album-art colours are worked out on the phone.

**Only if you turn on "Reply from the island"**, a notification's Reply button opens a text box under the preview. What you type is handed straight to that notification's app, exactly as the notification shade's reply box does; Gestura doesn't keep it, log it or send it anywhere else.

**Only if you turn on "Bluetooth devices"** in the island's settings (and allow Android's Nearby devices permission), Gestura shows a Bluetooth device's name and battery level when it connects or disconnects. It doesn't scan for devices.

**Only if you turn on "USB"** in the island's settings, Gestura shows when the phone is connected to a computer and the product name of a USB device (a keyboard, a drive) you plug in. It doesn't open or read the device.

**Only if you put a widget in the island**, Android asks you to allow Gestura to create widgets, and the widget's own app draws it inside the island, just as on a home screen. Gestura only shows it; it doesn't read, keep or send what the widget displays. Removing the widget in Gestura's settings gives it back.

**Only if you turn on "Show recent apps" in the shortcuts panel's settings** (it's off until you do), Gestura also remembers the names (package names) of the last 12 apps you opened, so the panel can show them. This list is kept only on your phone, in Gestura's private storage. It is not included in Android backups, is never sent anywhere, and is deleted when you turn the setting off or uninstall Gestura.

Apart from that list, the name of the app in front is used only at that moment, on your phone. It is never logged, stored or sent anywhere.

## Optional extra gestures

Every extra gesture is off until you turn it on in **Gestures**. Depending on which ones you turn on, Gestura:

- reads the motion sensors (accelerometer and gyroscope) to recognise chop, twist, back tap, shake, flip and put-away;
- reads the proximity sensor (near the earpiece) to recognise a hand wave, to notice the phone is in a pocket, and for pocket protection;
- watches the volume keys while "Hold a volume key" is on, to tell a hold from a press. A short press is passed straight back to Android as a normal volume change. Gestura never sees other keys: Android only gives it key events while this setting is on, and it ignores every key except volume up and volume down;
- with "Volume in the island" on, changes media volume itself when you press a volume key and shows the level in the island, using the same volume key events. During calls, while ringing and in camera apps, the keys are left to Android;
- checks whether music or video is playing, to listen for hand waves only then (if you keep that setting on);
- changes Do Not Disturb, ringer mode, silent mode, screen brightness, auto-brightness or auto-rotate, only when you choose those actions and grant Android's matching permission;
- mutes or unmutes media volume, and keeps the screen on with "Stay awake" until you turn it off or the screen goes off, only when you choose those actions;
- checks whether Wi-Fi, Bluetooth, location and battery saver are on, only to show their state in the shortcuts panel when you add them. Gestura can't switch these itself; tapping one opens Android's own controls.

Sensor readings are used in the moment to recognise a gesture, and then thrown away. They are never stored or sent anywhere.

Gestura does **not** read text on your screen and does not record what you type. Unless you turn on recent apps in the shortcuts panel, it does not keep track of which apps you use. Nothing it observes leaves your phone.

## Data stored on your phone

Gestura saves only your settings (for example, tap speed, chosen actions and your list of excluded apps), plus a few counters and flags for its own status checks. If you turn on recent apps in the shortcuts panel, it also keeps that list (see above). These stay in the app's private storage on your phone and are deleted when you uninstall it.

If Android backup is on for your phone, Android may include your settings (not the recent-apps list) in your Google account backup so they're restored on a new phone. Gestura itself sends nothing anywhere.

If you install Gestura from Google Play, it may ask Google Play to show the standard "rate this app" prompt after you've used it a while. That prompt is shown by Google Play; Gestura doesn't send any data for it.

## Reporting a problem

The "Report a problem" button lets you either email the developer (parthparakhiya.dev@gmail.com) through your own email app, or open a public bug report on GitHub in your browser. Both are pre-filled with your phone model, Android version, Gestura version, home-screen app and two Gestura settings, so the problem can be reproduced. Nothing is sent unless you choose to send it, and you can edit or delete any of it first. Emails are used only to answer your report. GitHub reports are public, and GitHub's own privacy policy applies to them.

## Permissions

| Permission | Why |
|---|---|
| Accessibility Service | Detect home-screen and lock-screen taps, and lock the screen |
| Vibrate | Optional haptic tick when an action runs |
| Notifications | Optional alert if Android turns Gestura's service off |
| See launchable apps | List your apps in the optional exclusion pickers (status bar, island notifications) |
| Run at startup | Keeps that alert's periodic check scheduled after a reboot |
| Do Not Disturb access | Only for flip to silence and the Do Not Disturb and Silent actions, after you grant it |
| Modify system settings | Only for brightness slide and the auto-rotate and auto-brightness actions, after you grant it |
| View Wi-Fi connections | Only to show whether Wi-Fi is on in the shortcuts panel. It can't change Wi-Fi or see networks you connect to |
| View network connections | Only for the island's optional Wi-Fi and VPN alerts (connected or not; no network names) |
| Notification access | Optional, granted in Android settings: the island's music, calls, timers, navigation, live updates and notification previews |
| Nearby devices | Optional, asked for only when you turn on the island's Bluetooth devices alert: device names and battery |
| High-rate sensors | Back tap needs the motion sensor read quickly to tell a tap from a bump |

Gestura does not request internet, location, contacts, storage, camera or microphone access. The flashlight action uses Android's torch API, which needs no camera permission. The camera action opens your camera app; Gestura itself never uses the camera.

## Children

Gestura is not directed at children and collects no data from anyone.

## Changes

If this policy changes, the updated version will be published at this same address, with a new date.

## Contact

For questions about this policy, email parthparakhiya.dev@gmail.com.
