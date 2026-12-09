#!/bin/bash
# Boots a headless emulator, installs the debug build of Gestura and runs the
# on-device checks: the double-tap core here, then every other gesture
# (tools/gesture-checks.sh). Run it after Android updates or detection changes.
#
#   export ANDROID_HOME=/path/to/Android/Sdk
#   export JAVA_HOME=/path/to/jdk            # for avdmanager
#   ./gradlew assembleDebug
#   tools/emulator-test.sh 35                # one API level; 31 (Android 12) and up, e.g. 37.2
#
# Exits 0 only if every check passes. Needs the system image for that API level
# (google_apis or google_apis_playstore, x86_64) and the SDK command-line tools.
set -u
API=${1:?usage: emulator-test.sh <api-level>}
SDK=${ANDROID_HOME:?set ANDROID_HOME to your Android SDK}
EXE=""; [ -f "$SDK/platform-tools/adb.exe" ] && EXE=".exe"
ADB="$SDK/platform-tools/adb$EXE"
APK="$(dirname "$0")/../app/build/outputs/apk/debug/app-debug.apk"
AVD=tapnap_api${API//./_}
AVD_DIR=${ANDROID_AVD_HOME:-$HOME/.android/avd}
PORT=$((5560 + 2 * (${API%%.*} - 30)))
SERIAL=emulator-$PORT
FAILED=0
EMU=""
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
pref() { A shell am broadcast -n com.gestura.app/.DebugPrefsReceiver --es key "$1" "${@:2}" >/dev/null; }
# Notifications on the lock screen (e.g. Android's "Set a screen lock" reminder, which
# Safety Center re-posts a while after the lock screen is turned on) can sit where the
# lock-screen checks tap. Snooze them before each of those checks.
snooze_all() {
  for key in $(A shell cmd notification list | tr -d '
' | grep -v '^-1|'); do
    A shell cmd notification snooze --for 3600000 "'$key'" >/dev/null 2>&1
  done
}

# Always shut the emulator down, even when the run fails or is interrupted.
cleanup() { A emu kill >/dev/null 2>&1; [ -n "$EMU" ] && kill "$EMU" 2>/dev/null; }
trap cleanup EXIT INT TERM

[ -f "$APK" ] || { echo "FAIL no debug APK at $APK (run ./gradlew assembleDebug)"; exit 1; }

echo "=== API $API ($AVD)"
TAG=""
for t in google_apis google_apis_playstore google_apis_ps16k; do
  [ -d "$SDK/system-images/android-$API/$t/x86_64" ] && { TAG=$t; break; }
done
[ -n "$TAG" ] || { echo "FAIL no x86_64 system image for android-$API"; exit 1; }
if [ ! -d "$AVD_DIR/$AVD.avd" ]; then
  AVDMANAGER="$SDK/cmdline-tools/latest/bin/avdmanager"; [ -n "$EXE" ] && AVDMANAGER="$AVDMANAGER.bat"
  echo no | "$AVDMANAGER" create avd -n $AVD -k "system-images;android-$API;$TAG;x86_64" -d pixel_6 --force >/dev/null 2>&1
fi
[ -d "$AVD_DIR/$AVD.avd" ] || { echo "FAIL could not create AVD ($TAG)"; exit 1; }
"$SDK/emulator/emulator$EXE" -avd $AVD -port $PORT -no-window -no-audio -no-boot-anim \
  -no-snapshot -gpu swiftshader_indirect -memory 3072 >/dev/null 2>&1 &
EMU=$!

for _ in $(seq 1 150); do
  [ "$(A shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break; sleep 2
done
[ "$(A shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] || { echo "FAIL boot timeout"; exit 1; }
echo "booted: Android $(A shell getprop ro.build.version.release | tr -d '\r')"
sleep 20  # first boot: let the launcher and Play services settle

# A build signed with another key (e.g. a release build) blocks the update.
if ! A install -r "$APK" >/dev/null 2>&1; then
  A uninstall com.gestura.app >/dev/null 2>&1
  A install "$APK" >/dev/null 2>&1 || { echo "FAIL could not install $APK"; exit 1; }
fi
echo "installed"
A shell pm clear com.gestura.app >/dev/null   # start from default settings, whatever earlier runs left
A shell settings put secure enabled_accessibility_services com.gestura.app/com.gestura.app.GesturaService
A shell settings put secure accessibility_enabled 1
A shell settings put system screen_off_timeout 600000
A shell locksettings set-disabled false >/dev/null    # emulators ship with no lock screen
A shell settings put secure lock_screen_lock_after_timeout 0   # lock as soon as the screen is off
for k in double_action triple_action status_bar_in_apps; do pref $k; done   # back to defaults
pref debug_dump --ez value true
snooze_all
sleep 6

read -r W H < <(A shell wm size | tail -1 | sed 's/.*: //; s/x/ /' | tr -d '\r')
CX=$((W / 2)); CY=$((H * 40 / 100)); SB=$((H / 70)); LY=$((H * 22 / 100))
log()    { A logcat -d -s Gestura | cut -c32- | grep -E "run |blocked" | tail -2 | tr '\n' ' '; }
wake()   { A shell dumpsys power | grep -E "^  mWakefulness=" | tr -d ' \r' | sed 's/mWakefulness=//'; }
focus()  { A shell dumpsys window | grep -oE "mCurrentFocus=[^}]+" | head -1; }
unlock() { A shell input keyevent KEYCODE_WAKEUP; sleep 1; A shell wm dismiss-keyguard; sleep 1.5; A shell input keyevent KEYCODE_HOME; sleep 2; }
result() { if [ "$2" = ok ]; then echo "PASS  $1"; else echo "FAIL  $1   [$3]"; FAILED=$((FAILED + 1)); fi; }
skip()   { echo "SKIP  $1   [$2]"; }
# Precondition for lock-screen checks: sleep, wake, and wait for the lock screen.
lockscreen() {
  snooze_all
  for _ in 1 2; do
    A shell input keyevent KEYCODE_SLEEP; sleep 2; A shell input keyevent KEYCODE_WAKEUP
    for _ in 1 2 3 4 5; do
      sleep 1; A shell dumpsys window | grep -q "isKeyguardShowing=true" && return 0
    done
  done
  return 1
}
# Precondition for the shade check: pull the shade down and confirm Quick Settings is on screen.
shade_open() {
  for _ in 1 2; do
    A shell input swipe $CX 10 $CX $((H * 70 / 100)) 400; sleep 2
    A exec-out uiautomator dump /dev/tty 2>/dev/null |
      grep -qE 'qs_pager|quick_qs_panel|quick_settings_panel|qqs_tile_layout|split_shade_status_bar' && return 0
  done
  return 1
}
# Precondition for the drawer check: the All Apps key on newer launchers, a swipe from empty space on older ones.
open_drawer() {
  if [ "${API%%.*}" -ge 37 ]; then A shell input keyevent KEYCODE_ALL_APPS
  else A shell input swipe $CX $((H * 55 / 100)) $CX $((H * 10 / 100)) 300; fi
  sleep 2.5
}
tap2()   { A logcat -c; A shell "input tap $1 $2; input tap $1 $2"; sleep 1.5; }
# A height on the lock screen that no notification covers (Safety Center re-posts one that won't snooze).
free_y() {
  local rows; rows=$(A exec-out uiautomator dump /dev/tty 2>/dev/null | tr '>' '\n' |
    grep -E 'resource-id="[^"]*(expandableNotificationRow|notification_shelf|notificationShelf)"' | grep -oE 'bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' |
    sed -E 's/bounds="\[[0-9]+,([0-9]+)\]\[[0-9]+,([0-9]+)\]"/\1 \2/')
  for y in $LY $((H * 70 / 100)) $((H * 62 / 100)) $((H * 78 / 100)); do
    local hit=no
    while read -r top bottom; do
      [ -n "$top" ] && [ "$y" -ge "$top" ] && [ "$y" -le "$bottom" ] && hit=yes
    done <<< "$rows"
    [ $hit = no ] && { echo "$y"; return; }
  done
  echo "$LY"
}

unlock; tap2 $CX $CY
L=$(log); S=$(wake); [[ "$L" == *"run LOCK on HOME -> true"* && "$S" != Awake ]] && r=ok || r=no
result "home double-tap locks" $r "$S | $L"

if lockscreen; then
  tap2 $CX "$(free_y)"
  L=$(log); S=$(wake); [[ "$L" == *"run LOCK on LOCK_SCREEN -> true"* && "$S" != Awake ]] && r=ok || r=no
  result "lock-screen double-tap turns display off" $r "$S | $L | $(A logcat -d -s Gestura | cut -c32- | tail -5 | tr '
' ' ') | $(A shell cmd notification list | tr '
' ' ')"
else skip "lock-screen double-tap turns display off" "lock screen never appeared"; fi

if lockscreen && shade_open; then
  tap2 $CX $((H * 50 / 100))
  L=$(log); S=$(wake); [[ "$L" != *"run LOCK on LOCK_SCREEN"* && "$S" == Awake ]] && r=ok || r=no
  result "lock screen with shade open is ignored" $r "$S | $L"
  A shell input keyevent KEYCODE_BACK; sleep 1
else skip "lock screen with shade open is ignored" "lock screen or shade never appeared"; fi

unlock; open_drawer
tap2 15 $((H / 2))
L=$(log); S=$(wake); [[ "$L" == *blocked* && "$S" == Awake ]] && r=ok || r=no
result "app drawer double-tap ignored" $r "$S | $L"

pref status_bar_in_apps --ez value true
unlock; A shell am start -n com.android.settings/.Settings >/dev/null; sleep 3
# A slow pull-down on the status bar strip must still open the shade.
A shell input swipe $CX $SB $CX $((H * 45 / 100)) 900; sleep 1.5
F=$(focus); [[ "$F" == *NotificationShade* ]] && r=ok || r=no
result "slow status-bar pull-down in an app opens the shade" $r "$F"
A shell cmd statusbar collapse; sleep 1.5

tap2 $CX $SB
L=$(log); S=$(wake); [[ "$L" == *"run LOCK on APP -> true"* && "$S" != Awake ]] && r=ok || r=no
result "status-bar double-tap in an app locks" $r "$S | $L"

# Every other gesture and feature.
SERIAL=$SERIAL ADB="$ADB" "$(dirname "$0")/gesture-checks.sh" | grep -v ' failed$'
FAILED=$((FAILED + ${PIPESTATUS[0]}))

C=$(A logcat -d -b crash | grep -c "com.gestura.app")
[ "$C" = 0 ] && r=ok || r=no; result "no crashes" $r "$C crash lines"

echo "$FAILED failed"
exit $FAILED
