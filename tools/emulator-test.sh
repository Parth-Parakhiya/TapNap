#!/bin/bash
# Boots a headless emulator, installs the debug build of TapNap and runs the
# core on-device checks. Run it after Android updates or detection changes.
#
#   export ANDROID_HOME=/path/to/Android/Sdk
#   export JAVA_HOME=/path/to/jdk-21
#   ./gradlew assembleDebug
#   tools/emulator-test.sh 35          # one API level; 31 (Android 12) and up
#
# Needs the system image for that API level (google_apis or
# google_apis_playstore, x86_64) and the SDK command-line tools.
set -u
API=${1:?usage: emulator-test.sh <api-level>}
SDK=${ANDROID_HOME:?set ANDROID_HOME to your Android SDK}
EXE=""; [ -f "$SDK/platform-tools/adb.exe" ] && EXE=".exe"
ADB="$SDK/platform-tools/adb$EXE"
APK="$(dirname "$0")/../app/build/outputs/apk/debug/app-debug.apk"
AVD=tapnap_api$API
AVD_DIR=${ANDROID_AVD_HOME:-$HOME/.android/avd}
PORT=$((5560 + 2 * (API - 30)))
SERIAL=emulator-$PORT
A() { "$ADB" -s $SERIAL "$@"; }
pref() { A shell am broadcast -n com.tapnap.app/.DebugPrefsReceiver --es key "$1" "${@:2}" >/dev/null; }

echo "=== API $API ($AVD)"
TAG=google_apis
[ -d "$SDK/system-images/android-$API/google_apis/x86_64" ] || TAG=google_apis_playstore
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
[ "$(A shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] || { echo "FAIL boot timeout"; kill $EMU; exit 1; }
echo "booted: Android $(A shell getprop ro.build.version.release | tr -d '\r')"
sleep 20  # first boot: let the launcher and Play services settle

A install -r "$APK" >/dev/null && echo "installed"
A shell settings put secure enabled_accessibility_services com.tapnap.app/com.tapnap.app.TapNapService
A shell settings put secure accessibility_enabled 1
A shell settings put system screen_off_timeout 600000
A shell locksettings set-disabled false >/dev/null    # emulators ship with no lock screen
for k in double_action triple_action status_bar_in_apps; do pref $k; done   # back to defaults
pref debug_dump --ez value true
sleep 6

read -r W H < <(A shell wm size | tail -1 | sed 's/.*: //; s/x/ /' | tr -d '\r')
CX=$((W / 2)); CY=$((H * 40 / 100)); SB=$((H / 70)); LY=$((H * 22 / 100))
log()    { A logcat -d -s TapNap | cut -c32- | grep -E "run |blocked" | tail -2 | tr '\n' ' '; }
wake()   { A shell dumpsys power | grep -E "^  mWakefulness=" | tr -d ' \r' | sed 's/mWakefulness=//'; }
unlock() { A shell input keyevent KEYCODE_WAKEUP; sleep 1; A shell wm dismiss-keyguard; sleep 1.5; A shell input keyevent KEYCODE_HOME; sleep 2; }
result() { if [ "$2" = ok ]; then echo "PASS  $1"; else echo "FAIL  $1   [$3]"; fi; }
tap2()   { A logcat -c; A shell "input tap $1 $2; input tap $1 $2"; sleep 1.5; }

unlock; tap2 $CX $CY
L=$(log); S=$(wake); [[ "$L" == *"run LOCK on HOME -> true"* && "$S" != Awake ]] && r=ok || r=no
result "home double-tap locks" $r "$S | $L"

A shell input keyevent KEYCODE_WAKEUP; sleep 2; tap2 $CX $LY
L=$(log); S=$(wake); [[ "$L" == *"run LOCK on LOCK_SCREEN -> true"* && "$S" != Awake ]] && r=ok || r=no
result "lock-screen double-tap turns display off" $r "$S | $L"

A shell input keyevent KEYCODE_WAKEUP; sleep 2
A shell input swipe $CX 10 $CX $((H * 70 / 100)) 400; sleep 2   # pull the shade down
tap2 $CX $((H * 50 / 100))
L=$(log); S=$(wake); [[ "$L" != *"run LOCK on LOCK_SCREEN"* && "$S" == Awake ]] && r=ok || r=no
result "lock screen with shade open is ignored" $r "$S | $L"
A shell input keyevent KEYCODE_BACK; sleep 1

unlock; A shell input swipe $CX $((H * 85 / 100)) $CX $((H * 25 / 100)) 250; sleep 2
tap2 15 $((H / 2))
L=$(log); S=$(wake); [[ "$L" == *blocked* && "$S" == Awake ]] && r=ok || r=no
result "app drawer double-tap ignored" $r "$S | $L"

pref status_bar_in_apps --ez value true
A shell input keyevent KEYCODE_HOME; sleep 1; A shell am start -n com.android.settings/.Settings >/dev/null; sleep 3
tap2 $CX $SB
L=$(log); S=$(wake); [[ "$L" == *"run LOCK on APP -> true"* && "$S" != Awake ]] && r=ok || r=no
result "status-bar double-tap in an app locks" $r "$S | $L"

C=$(A logcat -d -b crash | grep -c "com.tapnap.app")
[ "$C" = 0 ] && r=ok || r=no; result "no crashes" $r "$C crash lines"

A emu kill >/dev/null 2>&1; sleep 3; kill $EMU 2>/dev/null
