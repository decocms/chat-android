#!/usr/bin/env bash
# Release smoke test: the R8-shrunk, signed APK starts, draws the sign-in screen and
# survives the first network round trip (OAuth dynamic registration: OkHttp +
# kotlinx.serialization, the two things R8 breaks first), then opens the Custom Tab.
#
#   scripts/smoke-release.sh app/build/outputs/apk/release/app-release.apk
#
# Runs only on an emulator (ANDROID_SERIAL=emulator-*, or the only emulator attached):
# it uninstalls the app when the signature differs, which would sign a phone out.
set -euo pipefail

APK=${1:?usage: smoke-release.sh <apk>}
APP=cx.deco.android
ADB=${ADB:-$(command -v adb)}
OUT=${SMOKE_OUT:-artifacts/smoke}
mkdir -p "$OUT"

SERIAL=${ANDROID_SERIAL:-$($ADB devices | awk '$1 ~ /^emulator-/ && $2 == "device" {print $1; exit}')}
[[ "$SERIAL" == emulator-* ]] || { echo "SMOKE: no emulator (got '${SERIAL}'); refusing to touch a phone" >&2; exit 2; }
adb() { command "$ADB" -s "$SERIAL" "$@"; }
fail() { echo "SMOKE FAIL: $*" >&2; adb logcat -d > "$OUT/logcat.txt" || true; adb exec-out screencap -p > "$OUT/screen.png" || true; exit 1; }

end=$((SECONDS+180))
until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; do
  [ $SECONDS -ge $end ] && fail "emulator never finished booting"
  sleep 2
done

echo "SMOKE: installing $APK on $SERIAL"
if ! adb install -r "$APK" > "$OUT/install.txt" 2>&1; then
  grep -q "INSTALL_FAILED_UPDATE_INCOMPATIBLE\|signatures do not match" "$OUT/install.txt" || fail "install: $(cat "$OUT/install.txt")"
  adb uninstall "$APP" > /dev/null
  adb install "$APK" > "$OUT/install.txt" 2>&1 || fail "install: $(cat "$OUT/install.txt")"
fi
adb shell pm clear "$APP" > /dev/null
adb logcat -c

# Waits for a view by its test tag (testTagsAsResourceId) in a uiautomator dump.
wait_tag() {
  local tag=$1 deadline=$((SECONDS+${2:-30}))
  while [ $SECONDS -lt $deadline ]; do
    adb shell uiautomator dump /sdcard/smoke.xml > /dev/null 2>&1 || true
    adb shell cat /sdcard/smoke.xml 2> /dev/null > "$OUT/window.xml" || true
    grep -q "resource-id=\"$tag\"" "$OUT/window.xml" && return 0
    sleep 1
  done
  return 1
}
bounds_center() {
  grep -o "resource-id=\"$1\"[^>]*bounds=\"\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]\"" "$OUT/window.xml" | head -1 |
    sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/' |
    awk '{print int(($1+$3)/2), int(($2+$4)/2)}'
}
crashed() { adb logcat -d -b crash 2>/dev/null | grep -q "$APP" || adb logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime: Process: $APP" | grep -q .; }

adb shell am start -W -n "$APP/.MainActivity" > /dev/null
wait_tag auth.signIn 40 || fail "the sign-in screen never showed"
crashed && fail "crashed on launch"
adb exec-out screencap -p > "$OUT/signin.png" || true
echo "SMOKE: sign-in screen up"

read -r x y < <(bounds_center auth.signIn)
adb shell input tap "$x" "$y"
# Registration + PKCE, then the Custom Tab takes the screen. An error on the sign-in
# screen (auth.error) means the round trip broke.
end=$((SECONDS+40)); opened=""
while [ $SECONDS -lt $end ]; do
  crashed && fail "crashed after tapping Entrar"
  top=$(adb shell dumpsys activity activities | grep -m1 -E "mResumedActivity|topResumedActivity" || true)
  # Nothing resumed (mid-transition, or adb hiccuped): look again, it is not "opened".
  if [ -n "$top" ] && ! echo "$top" | grep -q "$APP/.MainActivity"; then opened="$top"; break; fi
  if wait_tag auth.error 1; then fail "sign-in error: $(grep -o 'resource-id="auth.error"[^>]*' "$OUT/window.xml" | head -1)"; fi
  sleep 1
done
[ -n "$opened" ] || fail "the sign-in page never opened"
echo "SMOKE: sign-in page opened ($(echo "$opened" | tr -s ' ' | cut -c1-120))"

pid=$(adb shell pidof "$APP" | tr -d '\r') || true
[ -n "$pid" ] || fail "the app process died"
# Only the app's own process: system apps (e.g. Settings) log ClassNotFoundException on their own.
adb logcat -d --pid="$pid" | grep -E "SerializationException|ClassNotFoundException|NoSuchMethodError|NoSuchFieldError|AbstractMethodError" | grep -v "^--" > "$OUT/r8-suspects.txt" || true
[ -s "$OUT/r8-suspects.txt" ] && fail "R8 suspects in logcat: $(head -3 "$OUT/r8-suspects.txt")"
adb exec-out screencap -p > "$OUT/signin-page.png" || true
adb shell input keyevent KEYCODE_BACK
echo "SMOKE OK: $APK"
