#!/usr/bin/env bash
# Installs the release APK on an emulator, opens every tab, collects screenshots + logcat.
set -x
mkdir -p smoke
APK=$(ls out/*universal.apk | head -1)
adb install -r "$APK" || adb install -r -t "$APK"
adb logcat -c
adb shell am start -W -n live.tufan.app/.ui.MainActivity --ez selftest true
sleep 25
adb exec-out screencap -p > smoke/0-home.png
for t in Movies Series Live Library Search MyList Settings; do
  adb shell am force-stop live.tufan.app
  adb shell am start -W -n live.tufan.app/.ui.MainActivity --es tab $t
  sleep 15
  adb exec-out screencap -p > smoke/$t.png
done
adb logcat -d > smoke/logcat.txt
grep -E "TufanDiag|AndroidRuntime|FATAL|live.tufan" smoke/logcat.txt | head -200 > smoke/summary.txt
cat smoke/summary.txt
exit 0
