set -eu
mkdir -p artifacts
adb install app/build/outputs/apk/debug/app-debug.apk
activity=cx.deco.android/.debug.GalleryActivity
failed=0
for mode in false true; do
 for tab in threads rooms agents usage; do
  adb shell am start -S -W -n "$activity" --ez dark "$mode" --es inbox "$tab"
  case "$tab" in
   threads) pattern='High|Alta' ;;
   rooms) pattern='Lançamento' ;;
   agents) pattern='@claude-2' ;;
   usage) pattern='40%' ;;
  esac
  ready=false
  for attempt in $(seq 1 10); do
   adb shell rm -f /sdcard/check.xml
   if adb shell uiautomator dump /sdcard/check.xml && adb exec-out cat /sdcard/check.xml > /tmp/current.xml &&
      grep -Fq 'package="cx.deco.android"' /tmp/current.xml && grep -Eq "$pattern" /tmp/current.xml; then
     if [ "$tab" != threads ] || grep -Eq 'Medium|Média' /tmp/current.xml; then
       ready=true
       break
     fi
   fi
   sleep 1
  done
  sleep 1
  adb exec-out screencap -p >"artifacts/inbox-$tab-$mode.png"
  if [ "$ready" != true ]; then
   echo "::error::Missing content in $tab (dark=$mode)"
   failed=1
  fi
 done
done
exit "$failed"
