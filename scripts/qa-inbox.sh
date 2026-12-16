set -eu
mkdir -p artifacts
adb install app/build/outputs/apk/debug/app-debug.apk
activity=cx.deco.android/.debug.GalleryActivity
for mode in false true; do
 for tab in threads rooms agents usage; do
  adb shell am start -S -W -n "$activity" --ez dark "$mode" --es inbox "$tab"
  sleep 4
  adb exec-out screencap -p >"artifacts/inbox-$tab-$mode.png"
  adb shell uiautomator dump /sdcard/check.xml
  adb exec-out cat /sdcard/check.xml | grep -F 'package="cx.deco.android"' >/dev/null
 done
done
