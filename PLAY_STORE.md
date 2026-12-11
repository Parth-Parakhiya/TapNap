# Publishing Gestura on Google Play

## 1. Back up the upload key (do this first)

`signing/` holds the upload key (`tapnap-upload.jks`) and its password (`keystore.properties`). It is git-ignored on purpose.

- **Copy the whole `signing/` folder somewhere safe and private**, such as a password manager or an encrypted drive. Never put it anywhere public.
- **If you lose it:** Play App Signing lets you request an upload key reset in Play Console, but that's a support process and takes time.

## 2. Build the release

```bash
./gradlew bundleRelease
# → app/build/outputs/bundle/release/app-release.aab
```

Before each new release, raise `versionCode` (and usually `versionName`) in `app/build.gradle.kts`.

## 3. Create the app in Play Console

- **App name (store title):** Double Tap Screen Off & Lock (28 of 30 characters). This is what people search for; the installed app is still called **Gestura** (that comes from `app_name` in the APK). Keep the title free of extra keywords: Play rejects keyword-stuffed titles.
- **Package:** `com.gestura.app`. It can't change after the first upload.
- **Default language:** English
- **App or game:** App. **Free or paid:** Free
- **Category:** Tools
- **Contact email:** parthparakhiya.dev@gmail.com (the in-app "Report a problem" email goes here too)
- **Privacy policy URL:** https://parth-parakhiya.github.io/TapNap/PRIVACY.html (served by GitHub Pages from `PRIVACY.md`; edit that file and push to update it)

### Store listing

**Short description (max 80 characters):**
> Double-tap to lock or wake. Plus chop, twist, edge swipes and more gestures.

**Full description:**
> Pixel phones can't lock with a double-tap. Gestura adds it, plus a set of optional gestures.
>
> **Double tap**
> • Double-tap any empty spot on your home screen to lock. No widget needed.
> • Double-tap the lock screen to turn the display back off.
> • Fingerprint and face unlock keep working, just like pressing the power button.
> • Smart about mistakes: taps in the app drawer, recent apps, on icons or after swipes are ignored.
> • Pick the action: lock, screenshot, flashlight, notifications, Quick Settings, recent apps or power menu.
> • Optional triple-tap for a second action.
> • Optional: double-tap the status bar to lock from inside any app. Games and apps you choose are excluded.
> • Works with the Pixel Launcher, Nova, Niagara and other launchers.
> • Quick Settings tile, haptic feedback, adjustable tap speed and a practice pad.
> • Tells you if Android ever switches it off.
>
> **More gestures (each off until you turn it on)**
> • Chop twice for the flashlight, twist for the camera, tap the back of the phone, shake, or flip it face down for Do Not Disturb.
> • Put the phone away to lock it, with pocket protection so nothing fires by accident.
> • Edge handles: swipe in, up, down or hold. Place them anywhere on either edge and set their length.
> • A floating button, a shortcuts panel, a hand wave over the screen, and a swipe on the status bar for brightness.
> • The shortcuts panel switches the flashlight, Do Not Disturb, vibrate, silent, media mute, auto-brightness and "stay awake" in place. It shows whether Wi-Fi, Bluetooth, location and battery saver are on, and opens Android's own controls for them, since Android doesn't let apps switch those.
> • Hold a volume key for an action of your choice.
> • An island around the camera: music with album art, a seek bar and controls; calls, timers and the recorder; navigation and live updates like deliveries and scores; new notifications with their buttons; a charging card with power and temperature; and system moments like headphones, ring mode and Do Not Disturb. Tap, hold or swipe it.
>
> Private by design: no internet access, no ads, no data collection. Gestura uses Android's Accessibility Service only to detect your taps and gestures, show the handles and button you turn on, and run the actions you pick. It never reads what's on your screen.

**Graphics (ready in `store/`):**
- `store/icon-512.png`: 512×512 app icon
- `store/feature-graphic-1024x500.png`: feature graphic
- `store/screenshots/`: 6 phone screenshots, 1080×1920 (9:16) with English captions: double-tap, home, motion gestures, shortcuts panel, edge gestures, privacy. Made with `tools/store_screenshots.py` from emulator captures (light theme). For translated listings, recapture in each language and translate the captions in that script.

**Translations:** the app ships in English, Spanish, German, French, Portuguese (Brazil), Hindi and Japanese. Add translated store listings in Play Console for the same languages.

## 4. App content forms

### Accessibility API declaration

Google restricts the Accessibility API for apps that aren't accessibility tools, so expect extra review. Gestura is declared with `isAccessibilityTool="false"` and shows a prominent disclosure before sending users to accessibility settings. That screen is `DisclosureDialog` in `HomeScreen.kt`.

Suggested answers:

- **Core functionality that requires the API:**
  > Gestura's only purpose is to let users lock their phone, or run another action they choose, by double-tapping the home screen or lock screen. Android provides no other API for detecting taps on the launcher or locking the screen without Device Admin (which disables biometric unlock). The service uses a 1×1 pixel accessibility overlay with FLAG_WATCH_OUTSIDE_TOUCH to receive touch-down events, window state events to know whether the home or lock screen is in front, and performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) to lock.
- **Data accessed:**
  > Window type and package name of the foreground window (package name is used only to recognise the launcher, and, if the user turns on the optional status-bar double-tap, to skip games and user-excluded apps), view IDs of specific system views (to avoid acting in the app drawer, recents, notification shade or PIN entry), and click/scroll event types. No on-screen text is read. Nothing is stored or transmitted; the app has no INTERNET permission.
- **Gestures:** the service declares `canPerformGestures` only to re-dispatch a single tap on the optional status-bar strip to the app underneath, so the strip never blocks status-bar controls.
- **Video:** Google will likely ask for a short screen recording showing the disclosure, enabling the service and the double-tap working.

### If the extra gestures ship (the `gestures` branch)

They add to the declaration above. Suggested extra text:

- **Core functionality:**
  > Optional gestures, each off by default: motion gestures (chop, twist, back tap, shake, flip, put away) read the accelerometer, gyroscope and proximity sensor; edge handles, a floating button, a shortcuts panel and the camera island are accessibility overlays (TYPE_ACCESSIBILITY_OVERLAY) that run actions the user picks or show system events (charging, headphones, ringer, Do Not Disturb, flashlight, unlock, airplane mode, Wi-Fi, VPN, auto-rotate, adaptive brightness, dark theme, Bluetooth and USB devices) and, with the user's separate notification access, live activities (media, calls, timers, navigation, progress) and notification previews around the camera (with "Reply from the island", off by default, a focusable overlay text box passes a typed reply to the notification's own reply action, as the notification shade does); an app widget the user picks can be shown in the island through AppWidgetHost, with Android's own bind-permission screen); "hold a volume key" uses FLAG_REQUEST_FILTER_KEY_EVENTS, requested at runtime only while that setting is on, to tell a hold from a press. Short presses are replayed as normal volume changes, and only volume up and down are examined. "Volume in the island" (off by default) uses the same flag, requested only while it is on, to change media volume itself and show the level in the island instead of Android's volume panel; calls, ringing and camera apps keep Android's own behaviour.
- **Data accessed:** adds sensor values (used in the moment, never stored), volume key events (only while "Hold a volume key" or "Volume in the island" is on), and whether media is playing. If the user turns on "Show recent apps" in the shortcuts panel settings (off by default, explained in the in-app disclosure), the package names of the last 12 foreground apps, taken from window state events, are kept in the app's private storage to show them in the panel. The list never leaves the device, is excluded from backup, and is deleted when the setting is turned off.
- **Gestures:** `canPerformGestures` is also used to pass a tap on an edge handle through to the app underneath.
- **Permissions to explain:** `ACCESS_NOTIFICATION_POLICY` (flip to silence, Do Not Disturb and Silent actions), `WRITE_SETTINGS` (brightness slide, auto-rotate and auto-brightness actions), `HIGH_SAMPLING_RATE_SENSORS` (back tap), `ACCESS_WIFI_STATE` (shows whether Wi-Fi is on in the shortcuts panel; the app can't change Wi-Fi, so tapping opens Android's Wi-Fi panel), `ACCESS_NETWORK_STATE` (the island's optional Wi-Fi and VPN alerts), `BLUETOOTH_CONNECT` (runtime, asked only when the user turns on the island's Bluetooth devices alert: device name and battery; no scanning). The island's notification listener is special access the user grants in Android settings; notifications are read on the device, held only while shown, and never stored or transmitted.
- **Video:** also show an edge swipe, the floating button and one motion gesture.

### Data safety

- **Does your app collect or share any of the required user data types?** No. Play counts data as "collected" only when it leaves the device; the optional recent-apps list (package names of recently opened apps) is processed only on the phone and excluded from backup, so it isn't collected. Mention it in the accessibility declaration (above) instead.
- **Is all user data encrypted in transit?** Not applicable (no data is transmitted).
- **Can users request data deletion?** Not applicable (no data is collected).

### Other forms

- **Ads:** No ads.
- **Content rating:** complete the questionnaire. Gestura is a utility with no user-generated content, so it should be rated "Everyone".
- **Target audience:** 18+ (simplest; not designed for children).
- **Government / financial / health features:** None.

## 5. Reduce review risk

Accessibility apps that aren't accessibility tools get close review, and each extra capability adds questions. Before investing in the store listing:

1. Upload the bundle to an **Internal testing** track first. Policy review starts there, so you learn Google's verdict early.
2. If the review objects to the in-app status-bar feature, you can ship without it. It's off by default and self-contained (`StatusBarStrip`, `isExcluded`, `canPerformGestures`), so it can be removed or hidden behind a build flag.

## 6. Release

1. **Internal testing:** upload the `.aab` to an Internal testing track first and install it from Play on your own phone.
   - **Uninstall the debug Gestura first.** It has the same app ID (`com.gestura.app`) but a different signing key, so Play can't install over it ("App not installed").
   - After installing from Play, turn Gestura's accessibility service back on. Settings return through Android backup if it's enabled.
2. **Production:** promote it once you've confirmed it works. New developer accounts may need a closed test with testers for a set period before production. Check Play Console's current requirements.
