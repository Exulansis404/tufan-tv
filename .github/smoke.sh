#!/usr/bin/env bash
# Installs the release APK on an emulator, opens every tab (phone and TV layouts),
# collects screenshots + logcat, and fails if the app crashes or a self-test fails.
set -x
mkdir -p smoke
APK=$(ls out/*universal.apk | head -1)
adb install -r "$APK" || adb install -r -t "$APK"
adb logcat -c
A=live.tufan.app/.ui.MainActivity
adb shell am start -W -n $A --ez selftest true
sleep 25
adb exec-out screencap -p > smoke/phone-home.png
for t in Movies Live Library Settings; do
  adb shell am force-stop live.tufan.app
  adb shell am start -W -n $A --es tab $t
  sleep 12
  adb exec-out screencap -p > smoke/phone-$t.png
done
# TV layout, driven with the D-pad like a remote (a key press first takes the emulator out of touch mode, as on a real TV)
adb shell input keyevent DPAD_LEFT
# TVs are landscape
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1
# browsing the rows on Home
adb shell am force-stop live.tufan.app
adb shell am start -W -n $A --es tab Home --ez forceTv true
sleep 20
for k in DPAD_DOWN DPAD_DOWN DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT; do adb shell input keyevent $k; sleep 0.6; done
sleep 1
adb exec-out screencap -p > smoke/tv-Home-browse.png
for k in DPAD_DOWN DPAD_DOWN DPAD_UP; do adb shell input keyevent $k; sleep 0.6; done
sleep 1
adb exec-out screencap -p > smoke/tv-Home-browse2.png
# frame timing while browsing up and down
adb shell dumpsys gfxinfo live.tufan.app reset > /dev/null
for k in DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_UP DPAD_UP DPAD_UP DPAD_UP DPAD_UP DPAD_UP; do adb shell input keyevent $k; sleep 0.5; done
adb shell dumpsys gfxinfo live.tufan.app | grep -E "Total frames|Janky|percentile|Slow|Frame deadline|Missed" | tee smoke/frames.txt
for t in Home Movies Live Library Settings; do
  adb shell am force-stop live.tufan.app
  adb shell am start -W -n $A --es tab $t --ez forceTv true
  sleep 18
  adb exec-out screencap -p > smoke/tv-$t.png
  adb shell input keyevent DPAD_RIGHT; sleep 1
  adb shell input keyevent DPAD_DOWN; sleep 1
  adb shell input keyevent DPAD_DOWN; sleep 1
  adb shell input keyevent DPAD_CENTER; sleep 8
  adb exec-out screencap -p > smoke/tv-$t-open.png
  adb shell input keyevent BACK; sleep 2
done
adb shell am force-stop live.tufan.app
adb shell am start -W -n $A --es tab Live --ez demoChannels true
sleep 10
adb exec-out screencap -p > smoke/phone-LiveDemo.png
adb shell am force-stop live.tufan.app
adb shell am start -W -n $A --es tab Live --ez demoChannels true --ez forceTv true
sleep 10
adb shell input keyevent DPAD_RIGHT; sleep 1
adb exec-out screencap -p > smoke/tv-LiveDemo.png
# TV search: menu -> Search, type, leave the keyboard, pick a suggestion
adb shell am force-stop live.tufan.app
adb shell am start -W -n $A --es tab Home --ez forceTv true
sleep 12
adb shell input keyevent DPAD_LEFT; sleep 1
for i in 1 2 3 4 5 6; do adb shell input keyevent DPAD_UP; sleep 0.4; done
adb shell input keyevent DPAD_CENTER; sleep 2
adb shell input text "aven"; sleep 4
adb exec-out screencap -p > smoke/tv-Search-typing.png
adb shell input keyevent BACK; sleep 1
adb shell input keyevent DPAD_DOWN; sleep 1
adb shell input keyevent DPAD_DOWN; sleep 1
adb exec-out screencap -p > smoke/tv-Search-sugg.png
adb shell input keyevent DPAD_CENTER; sleep 4
adb exec-out screencap -p > smoke/tv-Search-picked.png
adb shell input keyevent DPAD_DOWN; sleep 1
adb shell input keyevent DPAD_DOWN; sleep 1
adb exec-out screencap -p > smoke/tv-Search-after.png
adb logcat -d > smoke/logcat.txt
grep -E "TufanDiag|TufanFocus|AndroidRuntime|FATAL|^\s+at |Caused by" smoke/logcat.txt | head -300 > smoke/summary.txt
cat smoke/summary.txt
if grep -qE "FATAL EXCEPTION|TufanDiag: FAIL" smoke/logcat.txt; then
  echo "::error::App crashed or a self-test failed on the emulator"
  exit 1
fi
exit 0
