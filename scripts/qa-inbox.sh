set -eu
mkdir -p artifacts
adb install app/build/outputs/apk/debug/app-debug.apk
for mode in false true; do
 adb shell am start -S -W -n cx.deco.android/.debug.GalleryActivity --ez priority true --ez dark "$mode"
 sleep 5
 adb exec-out screencap -p >"artifacts/inbox-$mode.png"
 adb shell uiautomator dump /sdcard/inbox.xml
 adb exec-out cat /sdcard/inbox.xml | grep -Ei 'High|Alta' >/dev/null
 adb exec-out cat /sdcard/inbox.xml | grep -Ei 'Medium|Média' >/dev/null
done
