set -eu
mkdir -p artifacts
adb install app/build/outputs/apk/debug/app-debug.apk
activity=cx.deco.android/.debug.GalleryActivity
for mode in false true; do
 adb shell am start -S -W -n "$activity" --ez dark "$mode"
 sleep 4
 adb exec-out screencap -p >"artifacts/inbox-before-$mode.png"
 adb shell uiautomator dump /sdcard/before.xml
 adb shell input keyevent KEYCODE_HOME
 sleep 2
 adb shell am start -W --activity-single-top --activity-reorder-to-front -n "$activity"
 sleep 4
 adb exec-out screencap -p >"artifacts/inbox-after-$mode.png"
 adb shell uiautomator dump /sdcard/after.xml
 adb exec-out cat /sdcard/before.xml | grep -E 'text="(not connected|não conectado)"' >/dev/null
 adb exec-out cat /sdcard/after.xml | grep -E 'text="(connected|conectado)"' >/dev/null
done
