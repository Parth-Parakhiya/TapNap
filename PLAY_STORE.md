# Publishing TapNap on Google Play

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

- **App name:** TapNap
- **Default language:** English
- **App or game:** App. **Free or paid:** Free
- **Category:** Tools
- **Contact email:** your developer email
- **Privacy policy URL:** host `PRIVACY.md` publicly. A private GitHub repo won't work. Use GitHub Pages, a public gist or any web page.

### Store listing

**Short description (max 80 characters):**
> Double-tap your home screen to lock. Fingerprint unlock keeps working.

**Full description:**
> Pixel phones can't lock with a double-tap. TapNap adds it.
>
> • Double-tap any empty spot on your home screen to lock. No widget needed.
> • Double-tap the lock screen to turn the display back off.
> • Fingerprint and face unlock keep working, just like pressing the power button.
> • Smart about mistakes: taps in the app drawer, recent apps, on icons or after swipes are ignored.
> • Pick the action: lock, screenshot, flashlight, notifications, Quick Settings, recent apps or power menu.
> • Optional triple-tap for a second action.
> • Quick Settings tile, haptic feedback, adjustable tap speed and a practice pad.
> • Tells you if Android ever switches it off.
>
> Private by design: no internet access, no ads, no data collection. TapNap uses Android's Accessibility Service only to detect taps on the home and lock screens and to lock your phone. It never reads what's on your screen.

**Graphics you still need:**
- **512×512 icon:** export it from the adaptive icon in Android Studio (Image Asset → Launcher icon).
- **1024×500 feature graphic.**
- **At least 2 phone screenshots.**

## 4. App content forms

### Accessibility API declaration

Google restricts the Accessibility API for apps that aren't accessibility tools, so expect extra review. TapNap is declared with `isAccessibilityTool="false"` and shows a prominent disclosure before sending users to accessibility settings. That screen is `DisclosureDialog` in `TapNapScreen.kt`.

Suggested answers:

- **Core functionality that requires the API:**
  > TapNap's only purpose is to let users lock their phone, or run another action they choose, by double-tapping the home screen or lock screen. Android provides no other API for detecting taps on the launcher or locking the screen without Device Admin (which disables biometric unlock). The service uses a 1×1 pixel accessibility overlay with FLAG_WATCH_OUTSIDE_TOUCH to receive touch-down events, window state events to know whether the home or lock screen is in front, and performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) to lock.
- **Data accessed:**
  > Window type and package of the foreground window, view IDs of specific system views (to avoid acting in the app drawer, recents, notification shade or PIN entry), and click/scroll event types. No on-screen text is read. Nothing is stored or transmitted; the app has no INTERNET permission.
- **Video:** Google will likely ask for a short screen recording showing the disclosure, enabling the service and the double-tap working.

### Data safety

- **Does your app collect or share any of the required user data types?** No.
- **Is all user data encrypted in transit?** Not applicable (no data is transmitted).
- **Can users request data deletion?** Not applicable (no data is collected).

### Other forms

- **Ads:** No ads.
- **Content rating:** complete the questionnaire. TapNap is a utility with no user-generated content, so it should be rated "Everyone".
- **Target audience:** 18+ (simplest; not designed for children).
- **Government / financial / health features:** None.

## 5. Release

1. **Internal testing:** upload the `.aab` to an Internal testing track first and install it from Play on your own phone.
2. **Production:** promote it once you've confirmed it works. New developer accounts may need a closed test with testers for a set period before production. Check Play Console's current requirements.
