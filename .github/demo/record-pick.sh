#!/bin/bash
# The taste artist picker as an Indian guest meets it: no languages chosen yet, and nothing forced.
mkdir -p dumps-pick
P=com.wavy.app
snap(){ adb exec-out screencap -p > dumps-pick/$1.png; }
adb install -r wavy.apk | tail -1
for pm in POST_NOTIFICATIONS BLUETOOTH_CONNECT; do adb shell pm grant $P android.permission.$pm 2>/dev/null; done
adb shell settings put global wavy_ci_demo 1
adb shell cmd statusbar collapse
adb logcat -c
sleep 10
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 12
# the guest's own state: no languages ticked yet, country India (the default the guest flow writes)
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_artistpick --es demo_country in >/dev/null 2>&1
sleep 30
snap p1_picker_top
adb shell input swipe 540 1400 540 700 300; sleep 4
snap p2_picker_scrolled
# nothing is forced: Skip must be tappable with zero artists picked
c=$(python3 .github/demo/ui.py find '^Skip$' 2>/dev/null)
if [ -n "$c" ]; then adb shell input tap $c; echo "tapped Skip at $c"; else echo "SKIP NOT FOUND"; fi
sleep 6
snap p3_after_skip
adb logcat -d > dumps-pick/logcat.txt 2>&1
{
  echo "== picker opened"; grep -a "WavySet" dumps-pick/logcat.txt | grep -a "artist picker opened" | tail -2
  echo "== left the picker after Skip (no Skip on screen = yes)"; python3 .github/demo/ui.py find '^Skip$' >/dev/null 2>&1 && echo "still on picker (BAD)" || echo "left the picker (OK)"
  echo "== crashes"; grep -ac "FATAL EXCEPTION" dumps-pick/logcat.txt || true
  echo "== anr"; grep -ac "ANR in" dumps-pick/logcat.txt || true
} > dumps-pick/summary.txt
cat dumps-pick/summary.txt
