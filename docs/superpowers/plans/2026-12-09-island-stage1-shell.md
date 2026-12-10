# Island stage 1 (shell) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A working island around the camera hole that is invisible when idle, shows system
events and Gestura's own actions as alerts, shows charging as a live activity, responds to
tap / long-press / swipes, hides where it should, and has its own settings page. No
notification access yet; that is stage 2.

**Architecture:** Pure, unit-tested cores (`IslandState` arbiter, `IslandGeometry` cutout
fit, `IslandGesture` classifier, `BatteryTracker`) are driven by an `IslandController` owned
by `GesturaService`. Drawing happens in a large non-touchable Compose overlay. Touch goes to
a separate invisible window that tracks the pill's bounds, so nothing outside the pill is
ever blocked.

**Tech Stack:** Kotlin, Jetpack Compose (Material 3), Android accessibility overlays
(`TYPE_ACCESSIBILITY_OVERLAY`), JUnit 4 unit tests, adb emulator checks.

**Spec:** `docs/superpowers/specs/2026-12-09-dynamic-island-design.md` (stage 1 of "Delivery
in stages").

## Global Constraints

- minSdk 31. Stage 1 adds **no new manifest permissions**.
- Overlays are `TYPE_ACCESSIBILITY_OVERLAY` with
  `layoutInDisplayCutoutMode = LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS` and `fitInsetsTypes = 0`,
  like `Hud.kt`.
- No code copied from Expressive Cutout or Expressive Island (GPL-3.0).
- Every new user-facing string goes into `strings_gestures.xml` in all 7 locales: `values`,
  `values-de`, `values-es`, `values-fr`, `values-hi`, `values-ja`, `values-pt-rBR`. Escape
  apostrophes as `\'`, and edit non-ASCII text with a UTF-8 Python script
  (`python -X utf8`), not a heredoc.
- WindowManager calls are wrapped in `runCatching`. A crash in the service makes Android
  switch the accessibility service off.
- Screen off: island windows detached, no timers or receivers doing work.
- Build and test:
  `JAVA_HOME="/c/Program Files/Android/Android Studio1/jbr" ./gradlew -q testDebugUnitTest lintDebug assembleDebug`
- Commits: author `170645070+Parth-Parakhiya@users.noreply.github.com`, no Claude or
  Co-Authored-By trailer, branch `gestures`.

## Review Focus

1. **Rapid repeats.** Ringer flipped 5 times in a second shows one alert updating in place,
   not a backlog → `IslandStateTest.sameKeyReplacesInPlace`.
2. **Status bar beside the island.** Double-tapping the status bar next to the island still
   locks, and a tap on the island never counts as a status-bar tap → emulator check in
   Task 7.
3. **Island hidden or off.** Gestura's action feedback falls back to the normal HUD pill
   and is never lost → `HudRoutingTest` in Task 5.
4. **Screen off while expanded.** No island window remains. After screen on it is collapsed
   with the activities intact → `IslandStateTest.screenOffCollapses` plus the Task 7 check.
5. **Landscape or no top cutout.** The island hides in landscape, and with no cutout it
   centres under the status bar → `IslandGeometryTest.noCutoutCentresUnderStatusBar`,
   `landscapeCutoutNotAtTopHides`.

---

### Task 1: Island model and arbiter (`IslandState`)

**Files:**
- Create: `app/src/main/java/com/gestura/app/island/IslandModel.kt`
- Create: `app/src/main/java/com/gestura/app/island/IslandState.kt`
- Test: `app/src/test/java/com/gestura/app/island/IslandStateTest.kt`

**Interfaces:**
- Produces:
  - `enum class IslandPriority { CALL_INCOMING, CALL, TIMER, NAVIGATION, MEDIA, CHARGING }`,
    where declaration order is priority (first = highest).
  - `data class IslandContent(val icon: ImageVector?, val text: String, val detail: String? = null, val progress: Float? = null, val accent: Long? = null)`
    (accent is an ARGB colour; null = theme).
  - `data class IslandActivity(val key: String, val priority: IslandPriority, val startedAt: Long, val content: IslandContent, val open: PendingIntent? = null)`
  - `data class IslandAlert(val key: String, val content: IslandContent, val durationMs: Long)`
  - `class IslandState(expandTimeoutMs: Long = 6000)` with:
    - `data class View(val main: IslandActivity?, val second: IslandActivity?, val alert: IslandAlert?, val expanded: Boolean)`
    - `val view: View`
    - `fun upsert(a: IslandActivity)`
    - `fun remove(key: String)`
    - `fun post(alert: IslandAlert, now: Long)`
    - `fun dismissAlert(now: Long)`
    - `fun expand(now: Long)`
    - `fun collapse()`
    - `fun touch(now: Long)`
    - `fun swap()`
    - `fun screenOff()`
    - `fun tick(now: Long)`
    - `fun nextDeadline(): Long?`

- [ ] **Step 1: Write the failing tests** in `IslandStateTest`:
  - `mainIsHighestPriorityThenNewest`: upsert CHARGING@0 and MEDIA@10; main = MEDIA,
    second = CHARGING. Then upsert a second MEDIA "m2"@20; main = m2.
  - `swapPinsSecondUntilRemoved`: `swap()` makes CHARGING main; removing MEDIA leaves
    main = CHARGING and second = null; upserting a CALL then takes main (a pin never beats a
    higher priority that arrives later).
  - `alertShowsThenQueueAdvances`: post a(2000)@0 and b(2000)@100; `view.alert` = a;
    `tick(2000)` gives b; `tick(4000)` gives null; `nextDeadline()` is 4000 while b shows.
  - `sameKeyReplacesInPlace`: post ringer "Vibrate"@0, then ringer "Silent"@300, ringer
    "Ring"@600; the alert shows text "Ring", the queue is empty, and the deadline is 600 +
    duration.
  - `queueKeepsThreeNewest`: post 5 different keys with nothing expiring; after the current
    one expires, only the newest 3 of the remaining 4 follow, in order.
  - `alertsWaitWhileExpanded`: with a main activity, `expand(0)` then post x@100;
    `view.alert` is null while expanded. `collapse()` gives alert x with its timer starting
    at the collapse time (`tick(now)` uses the collapse time + duration).
  - `expandAutoCollapses`: `expand(0)`, `touch(4000)`; `tick(9999)` still expanded,
    `tick(10000)` collapsed.
  - `expandNeedsSomethingToShow`: `expand(0)` with no activity and no alert leaves
    `expanded = false`.
  - `screenOffCollapses`: expanded with an alert showing; `screenOff()` gives
    expanded = false and alert = null, and activities are kept.
- [ ] **Step 2: Run them, expect compile failure**
  Run: `./gradlew -q testDebugUnitTest --tests "com.gestura.app.island.IslandStateTest"`
  Expected: FAIL (unresolved `IslandState`).
- [ ] **Step 3: Implement `IslandModel.kt` and `IslandState.kt`** with the signatures above.
  Activities are a map by key. The queue is an `ArrayDeque`, capped at 3 by dropping the
  oldest queued item. The current alert's end time is stored. `nextDeadline()` is the min of
  the alert end and the expand timeout. No Android calls besides the
  `PendingIntent`/`ImageVector` types, which are only held.
- [ ] **Step 4: Run the tests, expect PASS.**
- [ ] **Step 5: Commit** `Island: state arbiter for activities, alerts and expansion`.

### Task 2: Cutout geometry and prefs

**Files:**
- Create: `app/src/main/java/com/gestura/app/island/IslandGeometry.kt`
- Modify: `app/src/main/java/com/gestura/app/GesturePrefs.kt` (keys, defaults)
- Test: `app/src/test/java/com/gestura/app/island/IslandGeometryTest.kt`, plus additions to
  `PrefsTest.kt`

**Interfaces:**
- Produces:
  - `data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int)`
  - `enum class IslandSize(val heightDp: Int, val slotDp: Int, val maxWidthDp: Int) { SMALL(30, 40, 300), MEDIUM(34, 48, 340), LARGE(38, 56, 380) }`
  - `data class Fit(val dxDp: Int, val dyDp: Int, val growDp: Int)`
  - `data class IslandGeometry(val visible: Boolean, val centerX: Int, val centerY: Int, val idleWidth: Int, val idleHeight: Int, val compactHeight: Int, val slot: Int, val maxWidth: Int, val hasCutout: Boolean)`
  - `fun islandGeometry(cutoutTop: Box?, rotationIsPortrait: Boolean, screenWidth: Int, statusBarHeight: Int, density: Float, size: IslandSize, fit: Fit): IslandGeometry`
  - GesturePrefs constants:
    - `ISLAND_ON = "island_on"` (default off)
    - `ISLAND_LOCK_SCREEN = "island_lock_screen"` (default on)
    - `ISLAND_ACTIONS = "island_actions"` (on)
    - `ISLAND_HAPTICS = "island_haptics"` (on)
    - `ISLAND_SIZE = "island_size"` (string, default `MEDIUM`)
    - `ISLAND_FIT_X`, `ISLAND_FIT_Y`, `ISLAND_FIT_GROW` (`"island_fit_x"`, `"island_fit_y"`,
      `"island_fit_grow"`, ints dp, default 0)
    - `ISLAND_COLLAPSE_S = "island_collapse_s"` (int, default 6)
    - Events, default on: `ISLAND_EV_CHARGING`, `ISLAND_EV_BATTERY`,
      `ISLAND_EV_HEADPHONES`, `ISLAND_EV_RINGER`, `ISLAND_EV_DND`, `ISLAND_EV_TORCH`
      (`"island_ev_charging"`, `"island_ev_battery"`, `"island_ev_headphones"`,
      `"island_ev_ringer"`, `"island_ev_dnd"`, `"island_ev_torch"`)
    - `ISLAND_EV_UNLOCK = "island_ev_unlock"` (default **off**, because Pixel already
      animates unlock)
    - `fun islandSize(context): IslandSize`
    - `fun islandFit(context): Fit`

- [ ] **Step 1: Failing tests**, all with density 3:
  - `centresOnPunchHole`: cutout `Box(492,30,588,126)`, width 1080, status bar 130 → centerX
    540, centerY 78, idleWidth = idleHeight = 96, visible.
  - `fitNudgesAndGrows`: same with `Fit(2,-1,3)` → centerX 546, centerY 75, idle 105×105.
  - `noCutoutCentresUnderStatusBar`: null cutout → `hasCutout = false`, centerX 540, centerY
    = statusBar/2, idleWidth 0 (nothing drawn at idle).
  - `landscapeCutoutNotAtTopHides`: `rotationIsPortrait = false` → `visible = false`.
  - `sizePresetScales`: `LARGE` → compactHeight = max(38dp×3, idleHeight) = 114, slot 168.
  - In `PrefsTest`: island event defaults are on, except unlock, which is off;
    `ISLAND_ON` is off.
- [ ] **Step 2: Run, expect FAIL.**
- [ ] **Step 3: Implement** `islandGeometry`. The compact height is
  `max(size.heightDp*density, idleHeight)`. Add the keys to `GesturePrefs`, extending
  `defaultOn` and `defaultInt` with the defaults above.
- [ ] **Step 4: Run, expect PASS.**
- [ ] **Step 5: Commit** `Island: cutout geometry and settings keys`.

### Task 3: Gesture classifier

**Files:**
- Create: `app/src/main/java/com/gestura/app/island/IslandGesture.kt`
- Test: `app/src/test/java/com/gestura/app/island/IslandGestureTest.kt`

**Interfaces:**
- Produces:
  - `enum class IslandGesture { TAP, LONG_PRESS, SWIPE_UP, SWIPE_DOWN, SWIPE_LEFT, SWIPE_RIGHT, NONE }`
  - `fun classify(dx: Float, dy: Float, durationMs: Long, maxTravel: Float, slop: Float, longPressMs: Long): IslandGesture`.
    `maxTravel` is the farthest the finger went from the down point. A swipe means
    |d| > 3×slop on the dominant axis. A tap means `maxTravel` ≤ slop and duration <
    longPressMs. A long press means `maxTravel` ≤ slop and duration ≥ longPressMs (also
    fired live by the view's timer). Anything else is NONE.

- [ ] **Step 1: Failing tests**, with slop 24 and longPress 400:
  - `tap`: (2,3,120,5) → TAP
  - `longPress`: (0,0,450,4) → LONG_PRESS
  - `swipeUp`: (5,-90,150,92) → SWIPE_UP
  - `swipeLeftWins`: (-100,30,150,104) → SWIPE_LEFT
  - `wanderIsNone`: (10,10,200,60) → NONE (wandered, ended near the start)
- [ ] **Step 2: Run, FAIL. Step 3: Implement. Step 4: Run, PASS.**
- [ ] **Step 5: Commit** `Island: gesture classifier`.

### Task 4: Overlay windows and Compose UI (`IslandOverlay`)

**Files:**
- Create: `app/src/main/java/com/gestura/app/island/IslandOverlay.kt` (two windows plus
  touch view)
- Create: `app/src/main/java/com/gestura/app/island/IslandUi.kt` (composables)
- Modify: `app/src/debug/java/com/gestura/app/DebugPrefsReceiver.kt` (test hooks)

**Interfaces:**
- Consumes: `IslandState.View`, `IslandGeometry`, `IslandSize`, `classify(...)` from
  Tasks 1–3.
- Produces:
  - `class IslandOverlay(service: AccessibilityService, onGesture: (IslandGesture) -> Unit, onOutside: () -> Unit)`
  - `fun show(view: IslandState.View, geo: IslandGeometry, haptics: Boolean)`
  - `fun hide()`
  - `fun raise()`: re-adds the touch window so it sits above `StatusBarStrip`
  - `val isShown: Boolean`
  - The windows have `params.title` `"GesturaIsland"` (drawing) and `"GesturaIslandTouch"`
    (touch), so `dumpsys window` checks can find them.

Implementation decisions:
- **Drawing window:** `MATCH_PARENT` width × (max expanded height + 32dp shadow room), at
  y = 0. Flags: `FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE | FLAG_LAYOUT_IN_SCREEN`.
  Composition uses `ViewCompositionStrategy.DisposeOnLifecycleDestroyed(owner)` so `raise()`
  and re-adds keep state.
- **Touch window:** an invisible `View`, gravity TOP|START, set to the pill's on-screen
  bounds. The bounds come from the drawing layout's `onGloballyPositioned`, updated only
  when they change by ≥ 1 px. Flags: `FLAG_NOT_FOCUSABLE | FLAG_WATCH_OUTSIDE_TOUCH`;
  `ACTION_OUTSIDE` calls `onOutside`. The touch handler tracks down, max travel and
  duration, calls `classify`, and fires LONG_PRESS live with `postDelayed`
  (`ViewConfiguration.getLongPressTimeout()`). Haptics: CLOCK_TICK on tap, LONG_PRESS on
  long press, GESTURE_END on swipes, when the haptics option is on.
- **Shapes:**
  - The pill is black (`Color.Black`); content uses `MaterialTheme` dark-scheme
    colours.
  - Idle draws a rounded rect of idleWidth × idleHeight at the cutout. It is black on the
    black camera, so invisible.
  - Compact: width = idleWidth + 2×slot (activity) or wrap-content up to `maxWidth`
    (alert), height = compactHeight. Leading slot = icon/art; trailing = detail or
    progress ring.
  - Second activity: a circle of compactHeight at `slot`/2 px right of the pill.
  - Expanded: a rounded 28dp card, width `maxWidth`, top-aligned to the cutout, showing
    the main activity large. Stage 1 has only CHARGING: battery %, ring, and "Full in …"
    from `BatteryManager.computeChargeTimeRemaining()` when > 0.
- **Motion:** `animateDpAsState`/`Animatable` with `spring(dampingRatio = 0.8f, stiffness = 380f)`
  for size and corner radius, and `spring(stiffness = 1500f)` fades for content.
- **Accessibility:** the pill has a `contentDescription` built from the content. Alerts
  use a polite live region, like `Hud`.
- **Debug hooks** in `DebugPrefsReceiver`, debug build only:
  - `--es island_alert "<text>"` posts a test alert.
  - `--ez island_charging true|false` upserts or removes a fake CHARGING activity at 57%.
  - `--es island_gesture TAP|LONG_PRESS|SWIPE_UP` simulates a gesture.

  These go through `IslandController.current` (from Task 5), so they're written in Task 5
  once the controller exists.

- [ ] **Step 1: Implement `IslandUi.kt` and `IslandOverlay.kt`** as decided above.
- [ ] **Step 2: Build.** Run the build command in Global Constraints. Expected: success,
  0 lint errors.
- [ ] **Step 3: Commit** `Island: overlay windows and UI`. It's verified on the emulator in
  Task 7, once the controller from Task 5 drives it.

### Task 5: Controller, service wiring, HUD routing, hide rules

**Files:**
- Create: `app/src/main/java/com/gestura/app/island/IslandController.kt`
- Modify:
  - `app/src/main/java/com/gestura/app/GesturaService.kt`: create and teardown, the
    `updateIsland(f)` hide rules, screen on/off, strip `raise()`
  - `app/src/main/java/com/gestura/app/Hud.kt`: a routing hook
  - `app/src/main/java/com/gestura/app/ActionRunner.kt`: alert keys for dnd, ringer and
    torch
  - `app/src/main/java/com/gestura/app/StatusBarStrip.kt`: an `onAttached` callback
- Test: `app/src/test/java/com/gestura/app/island/HudRoutingTest.kt`

**Interfaces:**
- Consumes: Tasks 1–4.
- Produces:
  - `class IslandController(service: GesturaService)`, with:
    - `fun setVisibleContext(show: Boolean)`
    - `fun screenOn()`
    - `fun screenOff()`
    - `fun post(alert: IslandAlert)`
    - `fun upsert(a: IslandActivity)`
    - `fun remove(key: String)`
    - `fun acceptsHud(): Boolean`: true only when the island is on, `ISLAND_ACTIONS` is
      on, and it's currently shown
    - `fun refreshSettings()`
    - `fun destroy()`

    Ticking uses one `Handler.postAtTime` at `state.nextDeadline()`, re-armed after every
    change and never repeating.
  - `Hud.show(icon, text, progress = null, durationMs = 1600, key = "hud")`. It first calls
    `router()` (a new constructor parameter `router: () -> ((IslandAlert) -> Boolean)?`).
    If that returns a sink that accepts the alert, it returns without showing the HUD pill.
  - Pure helper for the test: `fun routeHud(sink: ((IslandAlert) -> Boolean)?, alert: IslandAlert): Boolean`
    (true = the island took it).
  - Pure hide rule:
    `fun islandAllowed(on: Boolean, geoVisible: Boolean, locked: Boolean, lockPref: Boolean, pkg: String?, isHome: Boolean, statusBarHeight: Int, excluded: Boolean): Boolean`,
    implementing the rule in Step 3.
  - `companion object { @Volatile var current: IslandController? }`, set while the
    controller is alive. The debug receiver hooks from Task 4 use it; write them in this
    task.
  - Gestures on the island:
    - TAP: expand if there's something to show. Stage 1 has no app intents, except
      CHARGING, which opens battery settings (`Intent.ACTION_POWER_USAGE_SUMMARY`).
    - LONG_PRESS or SWIPE_DOWN: expand.
    - SWIPE_UP: collapse if expanded, otherwise dismiss the alert.
    - SWIPE_LEFT/RIGHT: dismiss the alert.
    - Outside tap: collapse.

- [ ] **Step 1: Failing test** `HudRoutingTest`:
  - `nullSinkFallsBack`: `routeHud(null, a)` is false.
  - `rejectingSinkFallsBack`: a sink returning false gives false.
  - `acceptingSinkTakesIt`: true.
  - `IslandAllowedTest`:
    - `hiddenInFullscreenApp`: pkg "a", not home, statusBarHeight 0 → false.
    - `shownOnHomeEvenWithoutStatusBar`: home, statusBarHeight 0 → true.
    - `hiddenWithShadeOpen`: unlocked, pkg null → false.
    - `lockScreenFollowsPref`: locked, lockPref false → false; true → true.
    - `hiddenInExcludedApp`: excluded → false.
    - `hiddenWhenGeometryInvisible`: geoVisible false → false.
- [ ] **Step 2: Run, FAIL. Step 3: Implement** the controller and the routing.
  - In `GesturaService`, add `updateIsland(f)` next to `updateEdges`/`updateBubble`. Show
    only when all of these hold:
    - `ISLAND_ON` is on.
    - `f != null`.
    - The geometry is visible (portrait, cutout at the top or none).
    - Not `(!f.locked && f.pkg == null)` (shade or Gestura's panel in front).
    - `f.locked` implies `ISLAND_LOCK_SCREEN`.
    - Not `(!f.isHome && !f.locked && f.statusBarHeight == 0)` (fullscreen).
    - `f.pkg` is null, home, or not excluded.
  - Call `island.screenOff()` alongside `hud?.hide()` on `ACTION_SCREEN_OFF`.
  - `StatusBarStrip` calls `onAttached()` after a successful `addView`; the service then
    calls `island?.raise()`.
  - `ActionRunner` passes `key = "dnd"`, `"ringer"` or `"torch"` to `hud()?.show` for
    those actions, so the system-event alert from Task 6 replaces the HUD's instead of
    queueing a duplicate.
  - The brightness slide uses `key = "brightness"`.
- [ ] **Step 4: Run all unit tests and build**, expect PASS and 0 lint errors.
- [ ] **Step 5: Commit** `Island: controller, service wiring, HUD routing`.

### Task 6: System events (`IslandEvents`, `BatteryTracker`)

**Files:**
- Create: `app/src/main/java/com/gestura/app/island/IslandEvents.kt`
- Create: `app/src/main/java/com/gestura/app/island/BatteryTracker.kt`
- Modify: `IslandController.kt` (start/stop events with screen and settings), strings ×7
- Test: `app/src/test/java/com/gestura/app/island/BatteryTrackerTest.kt`

**Interfaces:**
- Produces:
  - `class BatteryTracker`, with `fun update(level: Int, plugged: Boolean, now: Long): List<BatteryEvent>`
  - `sealed interface BatteryEvent`, with `data class Plugged(val level: Int)`,
    `data object Unplugged`, `data class Low(val level: Int)`
  - The first `update` after construction or `reset()` emits nothing (it's the sticky
    broadcast).
  - `Low` fires once when the level crosses down through 20 or through 10 while unplugged.
    It fires again only after the level has been back above that threshold.
  - `class IslandEvents(context, sink: IslandController)`, with `fun start()` and
    `fun stop()`.

- [ ] **Step 1: Failing tests:**
  - `firstReadingIsSilent`
  - `plugAndUnplug`: 50/false → 50/true emits `Plugged(50)`, then → `Unplugged`.
  - `lowFiresOncePerThreshold`: 21 → 20 emits `Low(20)`, 19 emits nothing, 10 emits
    `Low(10)`, 9 nothing; after plugging to 25 and unplugging, 20 emits again.
  - `noLowWhileCharging`.
- [ ] **Step 2: Run, FAIL. Step 3: Implement.** `IslandEvents` posts alerts with these keys
  and durations, each gated by its pref:
  - `charging`: Plugged → upserts a CHARGING activity (key `charging`, priority CHARGING)
    for as long as it's plugged and shows a 2500 ms alert "Charging · 57%" with a battery
    icon tinted green. Unplugged → removes the activity and shows "Not charging".
  - `battery`: Low → "Battery low · 20%", tinted error red, 3000 ms.
  - `headphones`: an `AudioDeviceCallback` (ignore the initial callback burst within 1 s of
    registering) for `TYPE_WIRED_HEADSET`, `TYPE_WIRED_HEADPHONES`,
    `TYPE_BLUETOOTH_A2DP`, `TYPE_BLE_HEADSET`, `TYPE_USB_HEADSET`. Shows
    "<productName> connected" / "disconnected", falling back to "Headphones", for 2500 ms.
  - `ringer`: `AudioManager.RINGER_MODE_CHANGED_ACTION` → "Ring" / "Vibrate" / "Silent",
    with the matching icon (the Apple silent-switch moment), 2000 ms.
  - `dnd`: `NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED` → "Do Not Disturb on"
    / "off", 2000 ms.
  - `torch`: `CameraManager.TorchCallback` (skip the first callback per camera) →
    "Flashlight on" / "off", 1600 ms.
  - `unlock`: `ACTION_USER_PRESENT`, forwarded by `GesturaService`'s existing receiver →
    "Unlocked" with a lock-open icon, 1200 ms.

  Receivers are registered with `RECEIVER_NOT_EXPORTED` where allowed. Everything starts on
  screen on and island on, and stops on screen off or island off. Add the strings in all 7
  locales.
- [ ] **Step 4: Run all tests and build**, expect PASS.
- [ ] **Step 5: Commit** `Island: system events and charging activity`.

### Task 7: Settings page, docs and end-to-end verification

**Files:**
- Modify: `Feature.kt` (`ISLAND(GesturePrefs.ISLAND_ON, Section.TOUCH, R.string.island_title, R.string.island_desc, R.string.island_how)`)
- Modify: `GesturesScreen.kt`. Add an `IslandOptions()` branch and an illustration
  result of null.
- Modify: `Icons.kt`. The `Feature.ISLAND` icon is `Icons.Rounded.Circle` or closest
  pill-like.
- Modify: `Illustrations.kt`. Add an island scene: a phone top with the pill growing from
  the hole.
- Strings ×7, `PRIVACY.md`, `PLAY_STORE.md`, `tools/gesture-checks.sh`.

`IslandOptions` sections, using the existing `PrefSwitch` and `Section` composables:
- **Alerts:** Charging, Battery low, Headphones, Ring & silent, Do Not Disturb, Flashlight,
  Unlock, Gestura actions.
- **Behaviour:** Show on lock screen; Collapse after (slider 3–15 s).
- **Look:** Size (Small / Medium / Large segmented); Fit to camera, which opens a sheet with
  X / Y / size steppers (±1 dp) while a live outline is drawn on the real island; Haptics.
- **Try it:** "Send a test alert" button that calls the controller through a service
  method `GesturaService.islandTest()`.
- **A note:** "Music, calls and notifications are coming next". This is replaced in
  stage 2.

- [ ] **Step 1: Implement the page, strings and illustration.** Then
  `./gradlew -q testDebugUnitTest lintDebug assembleDebug` gives PASS and 0 errors.
- [ ] **Step 2: Emulator verification (port 5600, AVD `tapnap_api37_2`).**
  - Enable a punch-hole cutout:
    `adb shell cmd overlay enable com.android.internal.display.cutout.emulation.hole`.
    If that overlay is missing, use whichever `cmd overlay list | grep cutout` offers.
  - Then, with `island_on` true:
    - Idle on home: `dumpsys window` lists `GesturaIsland`; a screenshot shows nothing
      visible beyond the hole.
    - `island_alert "Test"`: the screenshot shows the pill with "Test"; after 3 s it's
      gone.
    - `island_charging true`: the compact charging pill shows; a tap on the pill's centre
      expands it (screenshot); an outside tap collapses it.
    - Fullscreen hiding is covered by `IslandAllowedTest`. On the phone, also check it
      by playing a fullscreen video.
    - Screen off: `GesturaIsland` and `GesturaIslandTouch` are both absent.
    - Strip coexistence: with the status-bar double-tap on, double-tap at x = 150 in
      Settings locks; double-tap on the pill centre does not lock.
    - Toggle DND via the panel: one alert, not two.
- [ ] **Step 3: Add these as checks to `tools/gesture-checks.sh`**, using the existing
  `pref` / `check` helpers. Run the full suite:
  `ANDROID_HOME=c:/Users/parth/AppData/Local/Android/Sdk tools/emulator-test.sh 37.2`.
  Expected: 0 failed.
- [ ] **Step 4: Docs.**
  - `PRIVACY.md`, in the accessibility section: "Only if you turn on the island" — it
    draws at the top of the screen and listens for charging, headphones, ringer, Do Not
    Disturb, flashlight and unlock events, used in the moment and never stored.
  - `PLAY_STORE.md`: add the island to the description's "More gestures" list and to the
    accessibility declaration's overlay list.
- [ ] **Step 5: Install on the phone** (serial 67201FDDV002F9, only when connected) and
  hand over for the owner's test.
- [ ] **Step 6: Commit** `Island: settings page, docs and checks (stage 1)`. Push only
  when the owner says so.
