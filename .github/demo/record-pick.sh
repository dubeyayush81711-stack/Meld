#!/bin/bash
# The taste artist picker on the real build: no languages ticked yet, and nothing forced.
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
# signed in through the app's own demo door, so the picker has a real catalogue to show
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS" >/dev/null 2>&1
sleep 25
# then the taste picker opens live, with no language chosen and country India
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_artistpick --es demo_country in >/dev/null 2>&1
sleep 30
snap p1_picker_top
adb shell input swipe 540 1400 540 700 300; sleep 4
snap p2_picker_scrolled
c=$(python3 .github/demo/ui.py find '^Skip$' 2>/dev/null)
if [ -n "$c" ]; then adb shell input tap $c; echo "tapped Skip at $c"; else echo "SKIP NOT FOUND"; fi
sleep 6
snap p3_after_skip
adb logcat -d > dumps-pick/logcat.txt 2>&1
{
  echo "picker opened: $(grep -ac 'ci artist picker opened' dumps-pick/logcat.txt)"
  echo "left the picker after Skip:"; python3 .github/demo/ui.py find '^Skip$' >/dev/null 2>&1 && echo "  still on picker (BAD)" || echo "  left the picker (OK)"
  echo "crashes: $(grep -ac 'FATAL EXCEPTION' dumps-pick/logcat.txt)"
  echo "anr: $(grep -ac 'ANR in' dumps-pick/logcat.txt)"
} > dumps-pick/summary.txt
cat dumps-pick/summary.txt
