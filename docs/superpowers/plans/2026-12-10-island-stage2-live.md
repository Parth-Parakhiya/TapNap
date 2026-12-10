# Island stage 2: live activities, peeks and expressive cards

> Executed inline (superpowers:executing-plans), TDD on every pure part. Ledger:
> `.superpowers/sdd/2026-12-10-island-stage2-live/progress.md`.

**Goal:** Turn the stage-1 shell into a full island at Expressive Island's level or better:
music with album art, wavy seek bar and controls; timers, stopwatches and the recorder;
navigation; calls; Android 16 Live Updates and progress notifications (deliveries, rides,
scores); notification peeks with actions; a richer charging card; more system events. Everything
looks and moves like Pixel (Material 3 Expressive, Material You, album-art tint).

**Spec:** `docs/superpowers/specs/2026-12-09-dynamic-island-design.md` stages 2–5, widened by the
owner on 2026-12-10 ("just dive in, build all of it", Expressive Island as the bar). Study of
Expressive Island 0.1.29 (manifest and strings only, no code copied): notification listener +
accessibility overlay; MediaSessionManager active sessions; per-app parsers for Clock, Google
Recorder, Maps, Google Sports; `Notification.ProgressStyle`; battery watts/volts/temperature;
Bluetooth connect/disconnect; blur during morphs; peeks "collapsed first" or "expanded".

## Global constraints (carry over from stage 1)

- minSdk 31, targetSdk 37. No INTERNET permission. New permissions: the notification listener
  (special access, opt-in from the island page) and `BLUETOOTH_CONNECT` (runtime, requested only
  when the owner turns on Bluetooth devices). `ACCESS_NETWORK_STATE` (normal) for Wi-Fi/VPN.
- All WindowManager and binder calls in `runCatching`; nothing runs with the screen off; no
  polling except while an expanded card that shows live numbers is on screen.
- Strings in all 7 locales via a UTF-8 Python script. No Claude trailer, noreply author.
- No code, resources or assets from Expressive Island / Expressive Cutout.
- Notification text lives in memory only while shown; never logged (package names only).

## Design decisions

- **Look.** Collapsed pill stays black (it is the camera). Expanded cards are tinted from their
  content: album art's dominant colour for music (our own extraction), green for charging, the
  app's notification colour or Material You `surfaceContainer` otherwise. Content cross-fades
  with a short blur (Modifier.blur, API 31+) during morphs. Wavy progress from Material 3
  Expressive (`LinearWavyProgressIndicator`), flattening when paused.
- **Touch inside cards.** The drawing window stays non-touchable. Buttons and the seek bar
  register their window rects in a `HitTargets` registry; the touch window hit-tests taps and
  horizontal drags against it before treating them as island gestures.
- **Sources.** `IslandListener : NotificationListenerService` (same process) feeds
  `IslandController.current`. Pure `parseLive(NotifSnapshot)` maps a notification to a live
  kind: CALL (CallStyle / category call), TIMER (chronometer count-down or Clock timer),
  STOPWATCH (chronometer up), RECORDER (Google/Samsung recorder packages), NAVIGATION (Maps
  ongoing), LIVE (promoted ongoing / ProgressStyle / ongoing with determinate progress). Media
  comes from `MediaSessionManager` sessions, not notifications.
- **Peeks** (spec option C): default only notifications whose channel importance is below HIGH;
  setting "All notifications". Never ongoing, group summaries, silent (importance < DEFAULT),
  Gestura's own, excluded apps, or the app in front. Lock screen: VISIBILITY_SECRET shows nothing,
  PRIVATE shows app name only. Collapsed first (icon + title), tap to expand (full text + action
  buttons), swipe sideways dismisses from the system too.
- **Priorities.** CALL_INCOMING > CALL > TIMER (timer, stopwatch, recorder) > NAVIGATION > LIVE >
  MEDIA > CHARGING. Charging is a short alert on plug-in plus a quiet activity only when nothing
  else is active and the "Keep charging in the island" switch is on (default on).
- **Deferred (stated to the owner):** hosting app widgets inside the island, inline text reply
  (needs a focusable overlay; "Reply" opens the notification instead), replacing the system
  volume panel, foldable inner-display handling, USB attach/detach.

## Tasks

1. **Pure cores** — `NotifSnapshot`, `parseLive`, `peekDecision`, `dominantColor(IntArray)`,
   `mediaPosition(state, now)`, `chargingWatts(µA, mV)`, `formatClock(ms)`. Tests:
   `LiveParserTest`, `PeekDecisionTest`, `ColorsTest`, `MediaMathTest`.
2. **Model + state** — `IslandContent.live: LiveDetail?` (Media, Timer, Recorder, Navigation,
   Call, Progress, Charging) and `actions: List<IslandAction>`; `IslandPriority.LIVE`; quiet
   charging rule in `IslandState` (`quietCharging`). Tests extend `IslandStateTest`.
3. **Listener + media** — `IslandListener` (manifest, rebind), `MediaTracker`
   (active sessions, metadata, playback, controls, art bitmap scaled to 96 dp), routing peeks and
   live items into the controller; `HitTargets` + touch hit-testing + seek drag.
4. **Cards UI** — compact and expanded renderers per kind; wavy seek bar; album tint; recorder
   wave; charging wave + W / V / °C; timers tick only while shown; buttons with pressed state;
   blur morph.
5. **Events** — battery 5 %, Wi-Fi connected/lost, VPN, airplane mode, auto-rotate, adaptive
   brightness, dark theme, Bluetooth device connect/disconnect with battery (opt-in permission).
6. **Settings + docs + checks** — notification-access card, integrations switches, peek mode and
   per-app list, media pill timeout, keep-charging switch, events; strings ×7; PRIVACY/PLAY_STORE;
   emulator checks (debug MediaSession, `cmd notification post`, chronometer notification); install
   on the phone.
