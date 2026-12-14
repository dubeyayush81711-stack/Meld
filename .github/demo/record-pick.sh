#!/bin/bash
# The taste artist picker as it is met in setup: no languages ticked yet, and nothing forced.
mkdir -p dumps-pick
P=com.wavy.app
snap(){ adb exec-out screencap -p > dumps-pick/$1.png; }
tapt(){ for i in 1 2 3 4 5 6; do c=$(python3 .github/demo/ui.py find "$1") && { adb shell input tap $c; return 0; }; sleep 2; done; return 1; }
adb install -r wavy.apk | tail -1
for pm in POST_NOTIFICATIONS BLUETOOTH_CONNECT; do adb shell pm grant $P android.permission.$pm 2>/dev/null; done
adb shell settings put global wavy_ci_demo 1
adb shell cmd statusbar collapse
adb logcat -c
sleep 10
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 12
# signed in through the app's own demo door, then walked through setup the way a person walks it
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS" >/dev/null 2>&1
sleep 22
c=$(python3 .github/demo/ui.py find 'Accept & continue' 2>/dev/null) && { adb shell input tap $c; sleep 3; adb shell input keyevent 4; sleep 2; }
FOUND=no
for k in $(seq 1 14); do
  sleep 3
  if python3 .github/demo/ui.py find '^Skip$' >/dev/null 2>&1; then FOUND=yes; echo "picker reached at step $k"; break; fi
  tapt '^(Get started|Let.s go|Start listening|Done|Finish|Continue|Next|Allow|OK|Create|Continue as guest)$' >/dev/null 2>&1 || true
done
sleep 2
snap p1_picker_top
adb shell input swipe 540 1400 540 700 300; sleep 4
snap p2_picker_scrolled
# nothing is forced: Skip must work with zero artists picked
c=$(python3 .github/demo/ui.py find '^Skip$' 2>/dev/null)
if [ -n "$c" ]; then adb shell input tap $c; echo "tapped Skip at $c"; else echo "SKIP NOT FOUND"; fi
sleep 6
snap p3_after_skip
adb logcat -d > dumps-pick/logcat.txt 2>&1
{
  echo "picker reached: $FOUND"
  echo "left the picker after Skip:"; python3 .github/demo/ui.py find '^Skip$' >/dev/null 2>&1 && echo "  still on picker (BAD)" || echo "  left the picker (OK)"
  echo "crashes: $(grep -ac 'FATAL EXCEPTION' dumps-pick/logcat.txt)"
  echo "anr: $(grep -ac 'ANR in' dumps-pick/logcat.txt)"
} > dumps-pick/summary.txt
cat dumps-pick/summary.txt
