# Gestura Island — design

_2026-12-09 · status: approved (option C for notification peeks); building stage 1_

## Intent

Turn the camera hole into a live "island" that feels like a part of the Pixel's own system UI.
The aim is to take the best ideas from Expressive Cutout / Expressive Island, dynamicSpot,
Material Capsule and Apple's Dynamic Island, and build a better, original version. The owner
asked for "the best implementation", where "everything works and feels like part of the OS".

The island also gives Gestura's own actions (flashlight, Do Not Disturb, Stay awake…) a
natural place to report what they did. Gestura already shows that in a small pill at the top
(`Hud.kt`).

## Goals

1. **Invisible when idle.** At rest the island is a black shape exactly over the camera
   hole, so it can't be seen. Everything grows out of the hole.
2. **Live activities** (things that last): music, calls, timers and stopwatches, navigation
   and charging. Shown compact around the camera, expanded on demand.
3. **Two at once**, like Apple: the most important activity takes the pill and a second one
   shows as a small detached circle beside it.
4. **Alerts** (things that pass): notification peeks, system events and Gestura's own
   actions. They interrupt briefly and then give the island back.
5. **Gestures on the island:** tap, long-press, swipes, with haptics. It is a gesture app.
6. **Native look and motion:** Material 3 Expressive springs, Material You colours, the
   system font, black body matching the camera, no jank, no touch-blocking outside the pill.
7. **Private:** works fully on the device. Gestura still has no internet permission.
   Notification content is never stored or logged.

## Non-goals

- Anything that needs Shizuku or root: coloured privacy dots for camera, microphone and
  location; hiding system status-bar icons; silencing the system's own heads-up pop-ups.
- Dozens of styling knobs (icon library, per-event colours, gradient editors). Instead there
  are a few presets and a "fit to camera" calibration.
- Replacing the status bar, notification shade or lock screen.

## Anti-goals (would make it a failure even if it works)

- It blocks taps meant for apps, the status bar or the notification shade.
- It is visible or misaligned when idle, or flickers or janks on state changes.
- It shows private notification text on the lock screen when Android would hide it.
- It drains the battery when idle: no polling, nothing running with the screen off.
- It duplicates information awkwardly, for example two pills for one notification, with no
  way to stop it.

## Constraints

- **Platform:** minSdk 31, Kotlin, Jetpack Compose overlays drawn as
  `TYPE_ACCESSIBILITY_OVERLAY` from `GesturaService`, like the edge handles, the floating
  button, the panel and the HUD.
- **Licence:** Expressive Cutout and Expressive Island are GPL-3.0. They are used only as a
  feature reference; none of their code is copied.
- **Live data needs notification access.** Android only gives what's playing
  (`MediaSessionManager.getActiveSessions`) and notification content to an app with an
  enabled `NotificationListenerService`. Without it the island still works with system
  events and Gestura's own actions.
- **No new dangerous permissions.** Calls come from the dialer's `CallStyle` notification
  (caller name, answer and decline actions, chronometer), so no phone-state permission is
  needed. Battery comes from the sticky `ACTION_BATTERY_CHANGED`, headphones from
  `AudioDeviceCallback`, the torch from `TorchCallback`, unlock from `ACTION_USER_PRESENT`,
  ringer and DND from their broadcasts.
- **Play policy:** the accessibility declaration and the prominent disclosure must cover the
  island. Notification access gets its own in-app explanation before the system settings
  page. `PRIVACY.md`, `PLAY_STORE.md` and the Data safety answers need updating (still "no
  data collected").
- **Coexistence:** `StatusBarStrip` (the status-bar double-tap and brightness slide) lives
  in the same strip. The island's touch area must be carved out of it, and the strip must
  keep working beside the island.
- **Hide rules:** fullscreen (status bar hidden), landscape with the cutout not at the top,
  the notification shade or Quick Settings open, excluded apps, and screen off (detached, no
  work). Lock screen per setting.

## Approaches considered

- **A. Full island, notification access opt-in — chosen.** Everything in Goals. Without
  access, system events and Gestura actions only. Access adds music, calls, timers,
  navigation and notification peeks.
- **B. No notification access.** System events and Gestura actions only. Keeps the privacy
  story untouched, but the island would mostly sit idle. Rejected as too thin for "the best
  version".
- Building on a GPL fork was ruled out by the licence.

## How it works

### Shapes and states

```
idle        ( o )                    = exactly the camera hole, black, invisible
compact     ( ♪art   o   ∿∿∿ )       leading slot · camera · trailing slot
split       ( ♪art   o   1:23 ) (⏱)  main activity + detached circle (second activity)
alert       ( ▣ WhatsApp  o  Sam: on my way… )    grows wider, auto-returns
expanded    ╭──────────────────────────╮
            │ ▣ art  Song title         │
            │        Artist        ∿∿∿  │
            │ ━━━━━━━━●──────  1:02 3:40│
            │    ⏮      ⏯      ⏭        │
            ╰──────────────────────────╯
```

- The compact pill is centred on the hole. Leading and trailing slots sit either side.
- Height stays close to the status-bar height. Width adapts to the content within limits.
- Transitions are Material 3 Expressive spatial springs for size and corners, and
  effects springs for content fades.
- The window is resized only at state changes, never every frame. While animating it is
  sized to the larger of the two states, then shrinks to the target, so touches outside the
  pill always fall through.

### Activities and priority

From highest to lowest:

1. **Call, incoming:** a compact ringing indicator (caller name, pulsing green). It doesn't
   auto-expand, because Android shows its own incoming-call screen or pop-up at the same
   time; long-press expands to answer/decline if that pop-up was dismissed. _(Builder's
   call.)_
2. **Call, ongoing:** green phone icon and timer.
3. **Timer or stopwatch:** a clock-app ongoing notification with a chronometer, or an
   Android 16+ live-update/progress-style notification.
4. **Navigation:** the next turn and distance, from an ongoing notification in the
   navigation category or from Maps.
5. **Music or media:** album art on the left, an animated waveform tinted from the art on
   the right. Expanded shows title, artist, seek bar and controls, via `MediaController`.
6. **Charging:** the battery percentage and a charging ring, shown for a few seconds after
   plugging in, then as a quiet activity only if nothing else is active (setting).

The top two activities show at once: the main one in the pill and the second in the
detached circle. Tapping the circle swaps them.

### Alerts (transient)

- **Notification peek:** the app icon plus title and first line. Expand for the full text,
  the notification's action buttons and inline reply (`RemoteInput`). Swipe sideways to
  dismiss it from the system too (`cancelNotification`). It only peeks for notifications
  that would alert (not silent, not group summaries, not ongoing, not from Gestura, not from
  excluded apps).
- **Avoiding double pop-ups** _(owner chose C)_: Gestura can't stop Android's own heads-up
  banner. A setting, "Show in the island":
  - **Only ones Android doesn't pop up** (default): peek only when the notification's
    channel importance (from `Ranking`) is below `IMPORTANCE_HIGH`, so nothing ever shows
    twice. Chats keep using Android's banner.
  - **All notifications**: peek for everything, and show a hint linking to each app's
    notification settings (`ACTION_APP_NOTIFICATION_SETTINGS`) to turn off "Pop on screen".
- **System events:** charging on/off with %, battery low, headphones connected or
  disconnected (with device name when Android gives it), ring / vibrate / silent change (the
  Apple silent-switch moment), Do Not Disturb on/off, flashlight on/off, unlocked (a
  fingerprint glyph morphing to an open lock).
- **Gestura actions:** when the island is on, everything `Hud.show` displays (Do Not
  Disturb on, Media muted, brightness level with progress…) goes into the island instead of
  the separate HUD pill. With the island off, the HUD stays as it is.
- Alerts queue, each 2–4 s, and the activity comes back afterwards. A newer alert from the
  same source replaces the older one.

### Gestures on the island

| Gesture | Compact / alert | Expanded |
|---|---|---|
| Tap | open the activity's app (its content intent); for a peek, open the notification | — (taps hit buttons) |
| Long-press | expand (haptic tick) | — |
| Swipe up | collapse; dismiss an alert | collapse |
| Swipe left/right | media: next/previous track; peek: dismiss | media: next/previous |
| Swipe down | expand | — |
| Tap outside | — | collapse |

Expanded auto-collapses after a timeout (default 6 s, reset by interaction).

### Lock screen and privacy

- Activities show on the lock screen (setting, default on). Notification peeks on the lock
  screen follow the notification's visibility: `VISIBILITY_PRIVATE` shows the app and its
  public version only, `VISIBILITY_SECRET` shows nothing, and reply and actions require
  unlock.
- Notification text is held in memory only while shown. It is never written to prefs or
  logs; debug logs use the package name only.

### Fitting the camera

- The idle shape and centre come from `WindowInsets.displayCutout`: `boundingRectTop`, and
  `cutoutPath` for the shape on API 31+.
- A "Fit to camera" setting nudges the size and offset, with a live preview drawn over the
  real hole, for phones whose reported cutout is a bit off.
- No cutout, or the cutout is not at the top: the island centres under the status bar with
  a small idle dot hidden.

### Settings (new "Island" page in the Touch section)

- Use Island (main switch), with a how-it-works illustration like the other pages.
- **Live activities:** Music · Calls · Timers · Navigation · Charging (each a switch). These
  need notification access, granted inline with its own explanation; the switches show
  "Needs notification access" until it is granted.
- **Alerts:** Notifications (per-app exclusions, reusing the apps picker) · System events
  (charging, battery low, headphones, ringer, Do Not Disturb, flashlight, unlock) · Gestura
  actions.
- **Behaviour:** tap opens app or expands · show on lock screen · auto-collapse time.
- **Look:** size (Small / Medium / Large) · Fit to camera · haptics.
- A test row: "Send a test alert", "Test music" (a fake activity) for trying it out.

### Architecture

- `IslandListener : NotificationListenerService`: a new manifest service with
  `BIND_NOTIFICATION_LISTENER_SERVICE`. It classifies notifications into calls, timers,
  navigation, media and peeks, and feeds an in-process store. It also owns the
  `MediaSessionManager` listener, since active sessions need the listener's component.
- `IslandSources`: system events (battery, audio devices, ringer, DND, torch, unlock) and
  Gestura actions. They run only while the island is on and the screen is on.
- `IslandState`: a pure, unit-tested arbiter. Inputs are the activity set and the alert
  queue; the output is the current main, second, alert and expanded flag. All the priority,
  queueing and timeout rules live here.
- `IslandOverlay`: the Compose window owned by `GesturaService`, which already decides
  visibility for its other overlays (fullscreen, keyguard, excluded apps, screen off). It
  also handles gesture detection and haptics, and asks `StatusBarStrip` to exclude its rect.
- `Hud` routes to the island when it is on.

### Delivery in stages (each tested on the emulator, then on the phone)

1. Island shell: cutout fit, states and springs, gestures, settings page, HUD routing,
   system events, hide rules, StatusBarStrip coexistence.
2. Notification access flow and music.
3. Calls, timers and stopwatches, navigation, two-at-once.
4. Notification peeks: expand, actions, inline reply, dismiss, exclusions, lock-screen
   rules.
5. Polish: presets, fit to camera, translations (7 languages), privacy and Play docs, unit
   and emulator tests, store screenshot.

## Left to the builder

- Exact dimensions, spring stiffness and damping, timeouts and waveform drawing, tuned on
  the phone.
- How timers and navigation are recognised per app (Google Clock, Maps; others best effort).
- The emulator test approach (punch-hole cutout emulation overlay plus fake notifications
  posted by a debug receiver).
