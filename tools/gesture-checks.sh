#!/bin/bash
# On-device checks for every gesture and feature beyond the double-tap core.
# Runs against an emulator that is already booted, with the debug build installed
# and the accessibility service on (tools/emulator-test.sh does that, then calls this).
#
#   SERIAL=emulator-5600 ADB=/path/to/adb tools/gesture-checks.sh
#
# Fast motion (chop, twist, back tap, shake) can't be produced by an emulator, so
# those are checked from detection onwards: the debug build's "debug_fire" setting
# makes the service act as if the gesture was detected. Detection itself is covered
# by MotionRealisticTest and by traces recorded on real phones.
set -u
SERIAL=${SERIAL:?set SERIAL}
ADB=${ADB:?set ADB}
export MSYS_NO_PATHCONV=1
FAILED=0
A() {
  # Retry if the adb server drops out mid-run (it can be restarted by other tools on the PC).
  local out rc
  for _ in 1 2 3; do
    out=$("$ADB" -s "$SERIAL" "$@" 2>&1); rc=$?
    if [[ "$out" == *"cannot connect to daemon"* || "$out" == *"daemon not running"* || "$out" == *"device offline"* ]]; then
      sleep 2; "$ADB" start-server >/dev/null 2>&1; continue
    fi
    [ -n "$out" ] && printf '%s\n' "$out"
    return $rc
  done
  return 1
}
pref() { A shell am broadcast -n com.gestura.app/.DebugPrefsReceiver --es key "$1" "${@:2}" >/dev/null; sleep 0.4; }
on()  { pref "$1" --ez value true; }
off() { pref "$1" --ez value false; }
result() { if [ "$2" = ok ]; then echo "PASS  $1"; else echo "FAIL  $1   [$3]"; FAILED=$((FAILED + 1)); fi; }
glog()   { A logcat -d -s Gestura | cut -c32-; }
clear_log() { A logcat -c; }
focus()  { A shell dumpsys window | grep -oE "mCurrentFocus=[^}]+" | head -1; }
wake()   { A shell dumpsys power | grep -E "^  mWakefulness=" | tr -d ' \r' | sed 's/mWakefulness=//'; }
awake()  {
  [ "$(wake)" = Awake ] || { A shell input keyevent KEYCODE_WAKEUP; sleep 1.5; }
  A shell wm dismiss-keyguard; sleep 1
}
home()   { awake; A shell input keyevent KEYCODE_HOME; sleep 1.5; }
collapse() { A shell cmd statusbar collapse; sleep 1; }
# Frames ("l t r b") of Gestura's touchable overlay windows.
frames() { A shell dumpsys input | grep "com.gestura.app, id" | grep -v "NOT_TOUCHABLE" | grep -oE "frame=\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]" | tr -c '0-9\n' ' '; }
# The shortcuts panel is Gestura's only full-screen touchable window.
fullscreen() { frames | awk -v w=$W -v h=$H '$1 == 0 && $2 == 0 && $3 == w && $4 == h' | wc -l | tr -d ' '; }
M() { A shell input motionevent "$@"; }
sensor() { A emu sensor set "$@" >/dev/null; }
upright()  { sensor acceleration 0:9.81:0; }
facedown() { sensor acceleration 0:0:-9.81; }
far()  { sensor proximity 5; }
near() { sensor proximity 0; }

read -r W H < <(A shell wm size | tail -1 | sed 's/.*: //; s/x/ /' | tr -d '\r')
CX=$((W / 2)); SB=$((H / 70))
DENSITY=$(A shell wm density | tail -1 | grep -oE '[0-9]+$' | tr -d '\r')
dp() { echo $(( $1 * DENSITY / 160 )); }

A shell locksettings set-disabled false >/dev/null
A shell settings put secure lock_screen_lock_after_timeout 0
upright; far
collapse; home

# ---- triple tap ------------------------------------------------------------------
pref triple_action --es value NOTIFICATIONS
home; clear_log
A shell "input tap $CX $((H * 40 / 100)); input tap $CX $((H * 40 / 100)); input tap $CX $((H * 40 / 100))"; sleep 2
L=$(glog); F=$(focus)
[[ "$L" == *"run NOTIFICATIONS on HOME -> true"* && "$F" == *NotificationShade* ]] && r=ok || r=no
result "home triple-tap runs its own action" $r "$F | $(echo "$L" | grep run | tail -1)"
collapse
home; clear_log
A shell "input tap $CX $((H * 40 / 100)); input tap $CX $((H * 40 / 100))"; sleep 2
L=$(glog); [[ "$L" == *"run LOCK on HOME -> true"* ]] && r=ok || r=no
result "double-tap still locks with triple-tap set" $r "$(echo "$L" | grep run | tail -1)"
pref triple_action

# ---- edge handles ------------------------------------------------------------------
on edge_on; on edge_right_on; off edge_left_on
pref edge_right_position --ei value 500; pref edge_right_length_dp --ei value 200
awake; A shell am start -n com.android.settings/.Settings >/dev/null; sleep 2
A shell am start -a android.settings.DISPLAY_SETTINGS >/dev/null; sleep 2
EY=$((H / 2)); EX=$((W - 3)); IN=$((W - $(dp 120)))
edge_swipe() { clear_log; A shell input swipe $EX $EY $IN $(( EY + $1 )) 180; sleep 1.5; }

F0=$(focus); edge_swipe 0; F1=$(focus); L=$(glog)
[[ "$L" == *"edge RIGHT SWIPE_IN -> BACK"* && "$F1" != "$F0" ]] && r=ok || r=no
result "edge swipe in goes back" $r "$F0 -> $F1 | $(echo "$L" | grep edge | tail -1)"

edge_swipe -$(dp 110); F=$(focus); L=$(glog)
[[ "$L" == *"SWIPE_IN_UP -> HOME"* && "$F" == *Launcher* ]] && r=ok || r=no
result "edge swipe in and up goes home" $r "$F | $(echo "$L" | grep edge | tail -1)"

edge_swipe $(dp 110); F=$(focus); L=$(glog)
[[ "$L" == *"SWIPE_IN_DOWN -> NOTIFICATIONS"* && "$F" == *NotificationShade* ]] && r=ok || r=no
result "edge swipe in and down opens notifications" $r "$F | $(echo "$L" | grep edge | tail -1)"
collapse

home; clear_log
M DOWN $EX $EY; M MOVE $((W - $(dp 30))) $EY; M MOVE $((W - $(dp 60))) $EY; sleep 1; M UP $((W - $(dp 60))) $EY; sleep 1.5
L=$(glog); [[ "$L" == *"SWIPE_IN_HOLD -> SHORTCUTS_PANEL"* && $(fullscreen) = 1 ]] && r=ok || r=no
result "edge swipe and hold opens the shortcuts panel" $r "$(fullscreen) panel windows | $(echo "$L" | grep edge | tail -1)"
A shell input tap $CX $((H * 95 / 100)); sleep 1.5
[ "$(fullscreen)" = 0 ] && r=ok || r=no
result "tapping outside closes the shortcuts panel" $r "$(fullscreen) panel windows"

home; A shell input keyevent KEYCODE_SLEEP; sleep 2; A shell input keyevent KEYCODE_WAKEUP; sleep 2.5
A shell dumpsys window | grep -q "isKeyguardShowing=true" || echo "  (no lock screen showed)"
N=$(frames | awk -v w=$W '$3 == w' | wc -l)
[ "$N" = 0 ] && r=ok || r=no
result "edge handles hidden on the lock screen" $r "$N handle windows"
off edge_on


ran() { glog | grep -c "action $1 -> true"; }
# The floating button: Gestura's touchable window that isn't a 1-px strip, a handle or the panel.
bubble() { frames | awk -v w=$W -v h=$H '$3 - $1 > 2 && $3 - $1 < w / 3 && $4 - $2 < h / 3'; }

# ---- floating button ---------------------------------------------------------------
on bubble_on; home; sleep 1
read -r BL BT BR BB < <(bubble | head -1)
if [ -z "${BL:-}" ]; then
  result "floating button shows" no "no window"
else
  BX=$(((BL + BR) / 2)); BY=$(((BT + BB) / 2))
  clear_log; A shell input tap $BX $BY; sleep 1.5
  [[ $(ran SHORTCUTS_PANEL) -ge 1 && $(fullscreen) = 1 ]] && r=ok || r=no
  result "floating button tap opens the shortcuts panel" $r "$(fullscreen) panel | $(glog | grep action | tail -1)"
  A shell input tap $CX $((H * 95 / 100)); sleep 1.5
  clear_log; A shell "input tap $BX $BY; input tap $BX $BY"; sleep 2
  [[ $(ran LOCK) -ge 1 && "$(wake)" != Awake ]] && r=ok || r=no
  result "floating button double-tap locks" $r "$(wake) | $(glog | grep action | tail -1)"
  home; sleep 1
  M DOWN $BX $BY; M MOVE $BX $((BY - 100)); M MOVE $((W / 3)) $((H / 4)); M MOVE $((W / 4)) $((H / 4)); M UP $((W / 4)) $((H / 4)); sleep 1.5
  read -r NL NT NR NB < <(bubble | head -1)
  [[ -n "${NL:-}" && "$NL" -lt $((W / 2)) && "$NT" -lt "$BT" ]] && r=ok || r=no
  result "floating button can be dragged and snaps to an edge" $r "$BL,$BT -> ${NL:-?},${NT:-?}"
fi
off bubble_on; pref bubble_side; pref bubble_y

# ---- slide on the status bar for brightness ----------------------------------------
A shell appops set com.gestura.app WRITE_SETTINGS allow
A shell settings put system screen_brightness_mode 0
A shell settings put system screen_brightness 40
on brightness_slide_on
awake; A shell am start -n com.android.settings/.Settings >/dev/null; sleep 2.5
A shell input swipe $((W * 15 / 100)) $SB $((W * 85 / 100)) $SB 1200; sleep 1.5
UPB=$(A shell settings get system screen_brightness | tr -d '\r')
A shell input swipe $((W * 85 / 100)) $SB $((W * 20 / 100)) $SB 1200; sleep 1.5
DOWNB=$(A shell settings get system screen_brightness | tr -d '\r')
F=$(focus)
[[ "$UPB" -gt 40 && "$DOWNB" -lt "$UPB" && "$F" != *NotificationShade* ]] && r=ok || r=no
result "slide along the status bar changes brightness" $r "40 -> $UPB -> $DOWNB | $F"
collapse; off brightness_slide_on

# ---- hold a volume key -------------------------------------------------------------
# A real key press is needed: "input keyevent" bypasses accessibility key filtering.
# Root, confirmed by user id (adbd restarts, so give it a moment).
rooted() { [ "$(A shell id -u 2>/dev/null | tr -d '
')" = 0 ]; }
for _ in 1 2 3; do rooted && break; A root >/dev/null 2>&1; sleep 3; A wait-for-device; done
if rooted; then
  DEV=$(A shell getevent -pl 2>/dev/null | tr -d '\r' | awk '/^add device/ {d=$4} /KEY_VOLUMEUP/ {print d; exit}')
  key() { A shell "sendevent $DEV 1 $1 1; sendevent $DEV 0 0 0; sleep $2; sendevent $DEV 1 $1 0; sendevent $DEV 0 0 0"; sleep 1.5; }
  vol() { A shell cmd media_session volume --stream 3 --get 2>/dev/null | grep -oE "volume is [0-9]+" | grep -oE "[0-9]+"; }
  on volume_on; home; sleep 1
  A shell cmd media_session volume --stream 3 --set 5 >/dev/null 2>&1; sleep 4  # let the volume panel close
  clear_log; key 115 1.0
  [[ $(ran FLASHLIGHT) -ge 1 ]] && r=ok || r=no
  result "holding volume up runs its action" $r "$(glog | grep action | tail -1)"
  key 115 1.0  # flashlight back off
  # Android's first press only brings up the volume panel; the next one changes the volume.
  key 115 0.08; V0=$(vol); key 115 0.08; V1=$(vol)
  [[ -n "$V0" && "$V1" -gt "$V0" ]] && r=ok || r=no
  result "a short volume-up press still changes the volume" $r "$V0 -> $V1"
  clear_log; key 114 1.0
  [[ $(glog | grep -c "action ") = 0 ]] && r=ok || r=no
  result "volume down with no hold action is left alone" $r "$(glog | grep action | tail -1)"
  off volume_on
  # Volume in the island: the first press already changes media volume (no Android panel to
  # bring up first), the island shows the level, and holding the key keeps stepping.
  on island_on; on island_volume; home; sleep 1
  A shell cmd media_session volume --stream 3 --set 3 >/dev/null 2>&1; sleep 4
  # The level only stays up briefly, so look for it in the same shell call as the press.
  V0=$(vol)
  T=$(A shell "sendevent $DEV 1 115 1; sendevent $DEV 0 0 0; sleep 0.08; sendevent $DEV 1 115 0; sendevent $DEV 0 0 0; sleep 0.5; dumpsys input" |
    grep "GesturaIslandTouch" | grep -oE "frame=\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]" | head -1)
  sleep 1.5; V1=$(vol)
  [[ -n "$V0" && "$V1" = $((V0 + 1)) && -n "$T" ]] && r=ok || r=no
  result "volume in the island: one press, one step, level shown" $r "$V0 -> $V1, touch '$T'"
  key 115 1.0; V2=$(vol)
  [[ -n "$V2" && "$V2" -ge $((V1 + 3)) ]] && r=ok || r=no
  result "volume in the island: holding the key ramps" $r "$V1 -> $V2"
  off island_volume; off island_on
else
  echo "SKIP  volume key checks   [no root on this device]"
fi

# ---- flip to silence ----------------------------------------------------------------
A shell cmd notification allow_dnd com.gestura.app
A shell settings put global zen_mode 0
on flip_on; home; sleep 1
facedown; sleep 4
Z1=$(A shell settings get global zen_mode | tr -d '\r')
upright; sleep 3
Z2=$(A shell settings get global zen_mode | tr -d '\r')
[[ "$Z1" != 0 && "$Z2" = 0 ]] && r=ok || r=no
result "flip face down turns on Do Not Disturb, face up turns it off" $r "zen $Z1 then $Z2"
off flip_on

# ---- put away to lock --------------------------------------------------------------
on put_away_on; on put_away_face_down; off put_away_pocket
home; sleep 1; facedown; sleep 4.5
S=$(wake); upright
[[ "$S" != Awake ]] && r=ok || r=no
result "put away face down locks" $r "$S"
off put_away_face_down; on put_away_pocket
# Held to read (tilted back 40°), then turned upside down into a pocket.
home; sensor acceleration 0:7.5:6.3; sleep 2; sensor acceleration 0:-9.81:0; near; sleep 4
S=$(wake); far; upright
[[ "$S" != Awake ]] && r=ok || r=no
result "put away in a pocket locks" $r "$S"
home; sensor acceleration 0:7.5:6.3; sleep 2; near; sleep 4
S=$(wake); far; upright
[[ "$S" = Awake ]] && r=ok || r=no
result "covering the sensor while holding the phone still doesn't lock" $r "$S"
home; sleep 1; near; sleep 0.8; far; sleep 3
S=$(wake)
[[ "$S" = Awake ]] && r=ok || r=no
result "briefly covering the sensor doesn't lock" $r "$S"
off put_away_on; pref put_away_pocket; pref put_away_face_down

# ---- wave over the screen -----------------------------------------------------------
on wave_on; off wave_media_only; home; sleep 1.5
clear_log; near; sleep 0.25; far; sleep 2.5
L=$(glog); [[ "$L" == *"motion WAVE"* && "$L" != *"WAVE_TWICE"* && $(ran PLAY_PAUSE) -ge 1 ]] && r=ok || r=no
result "a wave runs its action" $r "$(echo "$L" | grep -E "motion|action" | tail -2 | tr '\n' ' ')"
clear_log; near; sleep 0.2; far; near; sleep 0.2; far; sleep 2.5  # second wave within 0.7 s
L=$(glog); [[ "$L" == *"motion WAVE_TWICE"* && $(ran NEXT_TRACK) -ge 1 ]] && r=ok || r=no
result "two waves run the second action" $r "$(echo "$L" | grep -E "motion|action" | tail -2 | tr '\n' ' ')"
off wave_on; pref wave_media_only

# ---- chop, twist, back tap, shake: from detection onwards ---------------------------
fire() { clear_log; pref debug_fire --es value "$1"; sleep 2; }
home; sleep 1
fire CHOP; [[ $(ran FLASHLIGHT) -ge 1 ]] && r=ok || r=no
result "chop runs the flashlight" $r "$(glog | grep action | tail -1)"
fire CHOP
fire BACK_TAP_2; [[ $(ran SCREENSHOT) -ge 1 ]] && r=ok || r=no
result "back tap takes a screenshot" $r "$(glog | grep action | tail -1)"
fire SHAKE; [[ $(ran NEXT_TRACK) -ge 1 ]] && r=ok || r=no
result "shake skips the track" $r "$(glog | grep action | tail -1)"
fire TWIST; F=$(focus); [[ $(ran CAMERA) -ge 1 ]] && r=ok || r=no
result "twist opens the camera" $r "$F | $(glog | grep action | tail -1)"
home; sleep 1
on pocket_guard; near; sleep 1
fire CHOP; L=$(glog)
[[ "$L" == *"ignored: in a pocket"* && $(ran FLASHLIGHT) = 0 ]] && r=ok || r=no
result "pocket protection stops motion gestures when covered" $r "$(echo "$L" | grep -E "pocket|action" | tail -1)"
far; sleep 1
off motion_lock_screen
A shell input keyevent KEYCODE_SLEEP; sleep 2; A shell input keyevent KEYCODE_WAKEUP; sleep 2.5
fire CHOP; [[ $(ran FLASHLIGHT) = 0 ]] && r=ok || r=no
result "motion gestures stay off on the lock screen unless allowed" $r "$(glog | grep action | tail -1)"
pref motion_lock_screen

# ---- island around the camera -------------------------------------------------------
# A centred punch-hole like a Pixel's, so the island has a camera to grow from.
A shell cmd overlay enable com.android.internal.display.cutout.emulation.emu01; sleep 3
# Emulators run on AC power, which the island rightly shows as a live charging pill: unplug for these checks.
A shell dumpsys battery unplug
islands() { A shell dumpsys window windows | grep "Window #" | grep -c "GesturaIsland}"; }
itouch()  { A shell dumpsys input | grep "GesturaIslandTouch" | grep -oE "frame=\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]" | head -1 | tr -c '0-9\n' ' '; }
ibr()     { A shell am broadcast -n com.gestura.app/.DebugPrefsReceiver "$@" >/dev/null; sleep 0.8; }
on island_on; home; sleep 1
[[ "$(islands)" = 1 && -z "$(itouch)" ]] && r=ok || r=no
result "island idle on home: drawn, nothing touchable" $r "$(islands) windows, touch '$(itouch)'"
ibr --es island_alert Test
[ -n "$(itouch)" ] && r=ok || r=no
result "island shows an alert" $r "touch '$(itouch)'"
sleep 3.5
[ -z "$(itouch)" ] && r=ok || r=no
result "island alert goes away by itself" $r "touch '$(itouch)'"

ibr --ez island_charging true
read -r IL IT IR IB < <(itouch)
if [ -z "${IL:-}" ]; then
  result "island shows charging" no "no touch window"
else
  IX=$(((IL + IR) / 2)); IY=$(((IT + IB) / 2))
  A shell input tap $IX $IY; sleep 1
  read -r EL ET ER EB < <(itouch)
  [[ -n "${EL:-}" && $((EB - ET)) -gt $(((IB - IT) * 2)) ]] && r=ok || r=no
  result "tapping the island opens its card" $r "$IL,$IT,$IR,$IB -> ${EL:-?},${ET:-?},${ER:-?},${EB:-?}"
  A shell input tap $CX $((H * 60 / 100)); sleep 1
  read -r CL CT CR CB < <(itouch)
  [[ -n "${CT:-}" && $((CB - CT)) = $((IB - IT)) ]] && r=ok || r=no
  result "tapping outside collapses the island" $r "${CL:-?},${CT:-?},${CR:-?},${CB:-?}"

  # The island's touch area sits above the status-bar strip: double-tapping it never locks.
  pref status_bar_in_apps --ez value true
  awake; A shell am start -n com.android.settings/.Settings >/dev/null; sleep 2.5
  read -r IL IT IR IB < <(itouch); IX=$(((IL + IR) / 2)); IY=$(((IT + IB) / 2))
  A shell "input tap $IX $IY; input tap $IX $IY"; sleep 2
  [ "$(wake)" = Awake ] && r=ok || r=no
  result "double-tap on the island doesn't lock" $r "$(wake)"
  A shell "input tap 150 $SB; input tap 150 $SB"; sleep 2
  [ "$(wake)" != Awake ] && r=ok || r=no
  result "double-tap on the status bar beside the island still locks" $r "$(wake)"
  awake; pref status_bar_in_apps
fi

home; A shell input keyevent KEYCODE_SLEEP; sleep 2
[ "$(islands)" = 0 ] && r=ok || r=no
result "island windows gone with the screen off" $r "$(islands) windows"
awake; home; ibr --ez island_charging false; sleep 1

# Do Not Disturb from a gesture: the action's message and the system event are one alert, not two.
A shell cmd notification allow_dnd com.gestura.app
A shell cmd notification set_dnd off; sleep 1   # through NotificationManager, so the action sees it off
pref chop_action --es value DO_NOT_DISTURB
fire CHOP; sleep 1.4
Z=$(A shell settings get global zen_mode | tr -d '\r')
[[ "$Z" != 0 && -z "$(itouch)" ]] && r=ok || r=no
result "Do Not Disturb from a gesture shows one island alert" $r "zen $Z, touch '$(itouch)'"
A shell cmd notification set_dnd off; pref chop_action

# Stage 2: live activities and peeks, through notification access.
DP=$(A shell wm density | grep -oE "[0-9]+" | tail -1); dp() { echo $(( $1 * DP / 160 )); }
A shell pm grant com.gestura.app android.permission.POST_NOTIFICATIONS
A shell cmd notification allow_listener com.gestura.app/com.gestura.app.island.IslandListener; sleep 2
home; ibr --ez island_timer true; sleep 1
[ -n "$(itouch)" ] && r=ok || r=no
result "a running timer shows in the island" $r "touch '$(itouch)'"
ibr --ez island_timer false; sleep 1
[ -z "$(itouch)" ] && r=ok || r=no
result "the timer leaves when its notification goes" $r "touch '$(itouch)'"

ibr --ez island_media true; sleep 1.5
read -r IL IT IR IB < <(itouch)
if [ -z "${IL:-}" ]; then
  result "playing music shows in the island" no "no touch window"
else
  result "playing music shows in the island" ok ""
  A shell logcat -c
  IX=$(((IL + IR) / 2)); IY=$(((IT + IB) / 2))
  A shell input tap $IX $IY; sleep 1
  read -r EL ET ER EB < <(itouch)
  [[ -n "${EB:-}" && $((EB - ET)) -gt $(dp 170) ]] && r=ok || r=no
  result "holding music opens the player card" $r "${EL:-?},${ET:-?},${ER:-?},${EB:-?}"
  A shell input tap $(((EL + ER) / 2)) $((EB - $(dp 43))); sleep 0.8
  A shell input tap $((EL + (ER - EL) * 2 / 3)) $((ET + $(dp 120))); sleep 0.8
  L=$(A shell logcat -d -s Gestura:D | grep "debug media")
  echo "$L" | grep -q paused && r=ok || r=no
  result "the card's pause button pauses the music" $r "$L"
  echo "$L" | grep -q seek && r=ok || r=no
  result "tapping the seek bar seeks" $r "$L"
fi
ibr --ez island_media false; home; sleep 6

pref island_peek_all --ez value true
TAG=peek$RANDOM   # a new key each run: an unchanged repost rightly doesn't peek again
# Post as the shell user: with adb running as root (for the volume key checks) Android rejects
# the post ("NameNotFoundException: root") yet the command still prints the notification.
AS=""; rooted && AS="su 2000 "
PO=$(A shell "${AS}cmd notification post -S bigtext -t Sam $TAG 'On my way'" | tail -1); sleep 1
P=$(A shell dumpsys notification --noredact | grep -c "$TAG")
[[ -n "$(itouch)" && "$P" -gt 0 ]] && r=ok || r=no
result "a new notification peeks out of the island" $r "touch '$(itouch)', posted $P, $PO"
read -r IL IT IR IB < <(itouch)
A shell input tap $(((IL + IR) / 2)) $(((IT + IB) / 2)); sleep 1
read -r EL ET ER EB < <(itouch)
[[ -n "${EB:-}" && $((EB - ET)) -gt $(((IB - IT) * 2)) ]] && r=ok || r=no
result "tapping a peek opens it" $r "${EL:-?},${ET:-?},${ER:-?},${EB:-?}"
A shell input swipe $((EL + 40)) $(((ET + EB) / 2)) $((ER - 40)) $(((ET + EB) / 2)) 150; sleep 1.5
P=$(A shell dumpsys notification --noredact | grep -c "$TAG")
[[ -z "$(itouch)" && "$P" = 0 ]] && r=ok || r=no
result "swiping a peek away clears the notification" $r "touch '$(itouch)', still posted $P"
pref island_peek_all

# Reply from the island. The debug hook posts a peek with a Reply action and logs what is sent,
# so this needs neither the island_reply setting nor a real messaging app.
home; sleep 6
A logcat -c
ibr --es island_reply_peek "Lunch?"
read -r IL IT IR IB < <(itouch)
A shell input tap $(((IL + IR) / 2)) $(((IT + IB) / 2)); sleep 1
read -r EL ET ER EB < <(itouch)
A shell input tap $((ER - 142)) $((EB - 90)); sleep 1.5   # Reply sits at the card's bottom right
RF=$(A shell dumpsys window windows | grep -A30 "GesturaReply}" | grep -oE "frame=\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]" | head -1 | tr -c '0-9\n' ' ')
[[ -n "$RF" ]] && r=ok || r=no
result "Reply on a card opens a box to type in" $r "card ${EL:-?},${ET:-?},${ER:-?},${EB:-?}"
if [[ -n "$RF" ]]; then
  read -r RL RT RR RB <<<"$RF"
  A shell input text "see%syou"; sleep 0.5
  A shell input tap $((RR - 122)) $(((RT + RB) / 2)); sleep 1   # Send sits at the box's right end
  S=$(A logcat -d | grep -c "debug reply sent: see you")
  B=$(A shell dumpsys window windows | grep -c "GesturaReply}")
  [[ "$S" -gt 0 && "$B" = 0 ]] && r=ok || r=no
  result "Send delivers the reply and closes the box" $r "sent $S, box windows $B"
fi
A shell cmd notification disallow_listener com.gestura.app/com.gestura.app.island.IslandListener
off island_on
A shell cmd overlay disable com.android.internal.display.cutout.emulation.emu01; sleep 2
A shell dumpsys battery reset

# Put back what these checks changed, so later runs start from defaults.
for k in pocket_guard edge_on edge_left_on edge_right_on edge_right_position edge_right_length_dp   bubble_on brightness_slide_on volume_on flip_on put_away_on wave_on motion_lock_screen island_on island_peek_all; do pref $k; done
A shell settings put global zen_mode 0

C=$(A logcat -d -b crash | grep -c "com.gestura.app")
[ "$C" = 0 ] && r=ok || r=no; result "no crashes" $r "$C crash lines"

echo "$FAILED failed"
exit $FAILED
