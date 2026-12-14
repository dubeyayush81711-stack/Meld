#!/bin/bash
# One language only: a real set built with Hindi as the only tick, then read back what went in.
mkdir -p dumps-sethi
P=com.wavy.app
snap(){ adb exec-out screencap -p > dumps-sethi/$1.png; }
adb install -r wavy.apk | tail -1
for pm in POST_NOTIFICATIONS BLUETOOTH_CONNECT; do adb shell pm grant $P android.permission.$pm 2>/dev/null; done
adb shell settings put global wavy_ci_demo 1
adb shell cmd statusbar collapse
sleep 10
adb shell input keyevent 82 >/dev/null 2>&1; sleep 3
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS" >/dev/null 2>&1
sleep 25
adb logcat -c
# Hindi is the only chosen language; the app builds the set itself
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_set_hi >/dev/null 2>&1
sleep 25
for i in $(seq 1 8); do
  c=$(python3 .github/demo/ui.py find 'APPROVE' 2>/dev/null)
  if [ -n "$c" ]; then adb shell input tap $c; echo "tapped approve at $c"; break; fi
  sleep 6
done
sleep 45
snap s1_set_hindi
for i in $(seq 1 12); do sleep 10; adb shell input keyevent 87 >/dev/null 2>&1; done
snap s2_after
adb logcat -d > dumps-sethi/logcat.txt 2>&1
LEAK='\((tamil|telugu|punjabi|bhojpuri|marathi|haryanvi|gujarati|kannada|malayalam|bengali|english)\)'
{
  echo "== the set was asked for in Hindi only"; grep -a "WavySet" dumps-sethi/logcat.txt | grep -a "languages=\[hindi\]" | tail -2
  echo "== every pick the app made (title + language tag)"; grep -a "WavySet : pick" dumps-sethi/logcat.txt | sed 's/.*WavySet : pick/WavySet : pick/' | tail -40
  echo "== picks naming another language (must be empty)"; grep -a "WavySet : pick" dumps-sethi/logcat.txt | grep -aiE "$LEAK" | head -10 || true
  echo "== other-language picks: $(grep -a "WavySet : pick" dumps-sethi/logcat.txt | grep -aiE "$LEAK" | wc -l) of $(grep -ac "WavySet : pick" dumps-sethi/logcat.txt)"
  echo "== plan answer"; grep -a "WavySet : plan answer" dumps-sethi/logcat.txt | tail -3 || true
  echo "== stops"; grep -a "WavyStop" dumps-sethi/logcat.txt | tail -5 || true
  echo "== crashes"; grep -ac "FATAL EXCEPTION" dumps-sethi/logcat.txt || true
  echo "== anr"; grep -ac "ANR in" dumps-sethi/logcat.txt || true
} > dumps-sethi/summary.txt
cat dumps-sethi/summary.txt
