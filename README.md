# Gestura

Double-tap the home screen to lock your Android phone. Double-tap the lock screen to turn the display back off. Fingerprint and face unlock keep working.

Built for Pixel phones, which don't have this gesture built in. Requires Android 12 or newer. The current build (targetSdk 37) is tested on Android 12 and 17 emulators and a Pixel on Android 17; Android 13–16 emulators were tested with the previous targetSdk 36 build.

## Features

- **Double-tap anywhere empty on the home screen.** No widget needed. Taps in the app drawer, recent apps, on icons and after swipes are ignored. Tested on the Pixel Launcher, Nova Launcher and Niagara Launcher; other launchers are covered by a launcher-independent app-grid detector. Open folders and an open keyboard (search) are respected too.
- **Double-tap the lock screen** to turn the display off without unlocking. Ignored when the PIN screen, notification shade, camera or a call is showing.
- **Double-tap the status bar inside any app** (optional, off by default). Swiping down still opens the shade; single taps pass through to the status bar (e.g. the call chip). Games and chosen apps can be excluded.
- **Choose the action:** lock (default), screenshot, flashlight, notifications, Quick Settings, recent apps or power menu.
- **Optional triple-tap** for a second action.
- **More gestures** (each optional, off by default), designed from how other phones' gestures behave:
  - **Motion:** chop chop (flashlight), twist twice (camera), back tap (double and triple), shake, flip to silence, put away to lock. Each has a sensitivity slider and a live "try it" pad; chop and twist can also run with the screen off (uses more battery).
  - **On screen:** edge handles with seven moves each (swipe in, in-and-up, in-and-down, swipe-and-hold, slide up, slide down, double-tap; place each handle anywhere along either edge and set its length on screen, and a plain swipe in goes back unless you choose another action), a draggable floating button, a shortcuts panel of actions and apps, and a slide along the status bar for brightness.
  - **Buttons and sensors:** hold volume up or down (short presses still change volume; never in calls or camera apps), and wave over the screen to pause or skip music.
  - **Pocket protection** stops motion gestures while the phone is in a pocket.
  - **More actions:** home, back, split screen, camera, assistant, open any app, media controls, volume panel, Do Not Disturb, ring/vibrate and auto-rotate.
- **Quick Settings tile**, haptic feedback, a fade-to-black lock animation, adjustable tap speed and a practice pad.
- **First-run setup** that explains the accessibility permission before asking for it.
- **Languages:** English, Spanish, German, French, Brazilian Portuguese, Hindi and Japanese, with Android 13's per-app language picker.
- **Settings backup** through Android's own backup.
- **After-update check:** after each Android update, a short checklist confirms everything still works.
- **Reminder** if Android turns the accessibility service off.

## How it works

Android only lets apps watch for taps and lock the screen through an accessibility service.

- **Seeing touches:** while the home or lock screen is showing, `TouchWatcher` keeps a 1×1 px invisible window with `FLAG_WATCH_OUTSIDE_TOUCH`. Android tells it each time a finger goes down anywhere else, without blocking the touch or revealing where it landed.
- **Counting taps:** `TapSequenceDetector` counts the touches. It's pure Kotlin and unit tested.
- **Spotting swipes and icon taps:** if the launcher or System UI reports a click, scroll or screen change between touches, the touch was a swipe or an icon tap, not a tap on empty space.
- **Inside apps:** `StatusBarStrip` covers just the status bar (only while it's visible) and classifies its own touches with `StripGesture`. A lone tap is re-dispatched with `dispatchGesture` so it still reaches what's underneath.
- **Blocked screens:** some screens look like the home or lock screen but must never trigger an action. Gestura recognises them by Pixel-internal view names (`apps_view`, `overview_panel`, `quick_settings_container`, `keyguard_security_container`, …), plus `LauncherGuard`'s generic rule that any large scrolling grid is an app drawer. Android updates may rename these, which is why the after-update check exists.
- **Locking:** `GLOBAL_ACTION_LOCK_SCREEN` behaves like the power button, so biometrics keep working.
- **Motion gestures:** `MotionHub` registers only the sensors the enabled gestures need, at the lowest rate that works, and only while the screen is on unless a gesture's "screen off too" option is set (then it uses wake-up sensors with batching). The detectors in `MotionDetectors.kt` are pure Kotlin and unit tested with synthetic sensor traces.
- **Edges, floating button and panel:** accessibility overlays (`EdgeHandles`, `FloatingButton`, `ShortcutsPanel`). Edge handles use `systemGestureExclusionRects` so Android's back swipe still works on the rest of the edge; `EdgeGesture` classifies the move.
- **Volume hold:** `VolumeKeys` asks for key events only while a hold action is set, and replays short presses with `adjustSuggestedStreamVolume`, so the normal volume panel still appears.

## Building

Open the project in Android Studio, or use the command line:

```bash
./gradlew testDebugUnitTest   # unit tests
./gradlew installDebug        # install on a connected phone
./gradlew bundleRelease       # signed Play Store bundle (needs signing/, see PLAY_STORE.md)
```

On-device checks for any Android version (needs that version's emulator image):

```bash
ANDROID_HOME=/path/to/Sdk tools/emulator-test.sh 35
```

Debug builds log detection decisions under the `Gestura` tag (`adb logcat -s Gestura`). They also include a test hook for changing settings from a PC:

```bash
adb shell am broadcast -n com.gestura.app/.DebugPrefsReceiver --es key triple_action --es value FLASHLIGHT
```

To tune motion gestures, `adb shell am broadcast -n com.gestura.app/.DebugPrefsReceiver --es key debug_record_sensors --ez value true` records raw sensor values to the app's `files/sensors.csv`.

`adb shell input keyevent` can't test volume-key holds: injected keys skip accessibility key filtering. On a rooted emulator, use `sendevent` on the keyboard device instead.

## Privacy

Gestura has no internet permission. It does not read on-screen text or collect any data. See [PRIVACY.md](PRIVACY.md).

## License

Copyright 2026 Parth Parakhiya

Licensed under the [Apache License, Version 2.0](LICENSE).
