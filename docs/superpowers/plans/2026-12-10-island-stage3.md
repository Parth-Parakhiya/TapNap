# Island stage 3: tap-to-open cards and the deferred features

> Executed inline (superpowers:executing-plans), TDD on every pure part. Ledger:
> `.superpowers/sdd/2026-12-10-island-stage3/progress.md`.

**Goal:** Finish the island's "left for later" list and make it open like Expressive Island:
a tap on the pill opens its card. Adds app widgets in the island, inline reply, the island as
the volume panel, foldable / corner-camera handling and USB events, and clears stage 2's
deferred minors.

**Spec:** `docs/superpowers/specs/2026-12-09-dynamic-island-design.md` (stages 2–5) and the
stage 2 plan's "Deferred" list, requested by the owner on 2026-12-10 ("continue with the left
for later part … add card so when i click the island it expands just like the inspiration app").

## Global constraints (carry over)

- minSdk 31, targetSdk 37, no INTERNET. All WindowManager / binder calls in `runCatching`.
- Strings ×7 via the UTF-8 generator. No Claude trailer, noreply author. Push only when asked.
- No code or assets from Expressive Island / Expressive Cutout.
- New behaviour that touches keys, typing or other apps' widgets is opt-in (off by default).

## Decisions

- **Tap:** tap on a compact activity or peek opens its card; tap on the card opens the app;
  hold on the compact pill opens the app directly; tap on a plain alert dismisses it.
  Charging's card opens battery usage on tap.
- **Foldables / corner cameras:** a cutout whose centre is far from the screen's centre (e.g.
  a fold's inner screen) gets a centred floating pill with no idle shape; geometry is refreshed
  on display changes (fold/unfold).
- **USB:** "Connected to a computer" (data) and USB device attached/detached (name), off by
  default.
- **Volume:** opt-in "Volume in the island": in normal audio mode volume keys change media
  volume without Android's panel and the island shows a level pill you can drag. Calls, ringing
  and camera apps keep Android's behaviour. Works with "hold a volume key".
- **Reply:** a notification action with free-form RemoteInput gets a Reply button; it opens a
  small focusable text window under the card; Send fills the RemoteInput and fires the action.
- **Widgets:** opt-in; the user picks one widget (Gestura's own Material picker over
  `installedProviders`, then Android's bind / configure screens). A tap on the idle island
  opens a widget card; touches on it are forwarded to the widget view.

## Tasks

1. Tap rules — pure `tapAction(view)`; controller uses it; help strings.
2. Edge-aware geometry + display listener.
3. USB events.
4. Volume in the island — pure `volumeRoute(...)`, `volumeIndex(fraction, max)`; VolumeKeys
   integration; level pill with drag.
5. Inline reply — pure `replyInput(...)` choice; reply window; sending.
6. Widgets — host, picker, bind/configure, idle tap, widget card, touch forwarding.
7. Deferred minors — image cache per key, bars at ~12 fps, event restart only for event keys,
   unused params; settings for 3–6; docs; emulator checks; phone install.
