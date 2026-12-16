#!/bin/bash
# Measure where the bottom navigation actually sits, at a phone's portrait size and at his tablet's landscape size.
# No guessing: the accessibility dump gives the pill's real bounds and dumpsys gives the system bar's real frame.
mkdir -p dumps-nav
P=com.wavy.app
snap(){ adb exec-out screencap -p > dumps-nav/$1.png; }
dump(){ adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > "/tmp/$1.xml" 2>/dev/null; cp "/tmp/$1.xml" "dumps-nav/$1.xml" 2>/dev/null; }

adb wait-for-device
for i in $(seq 1 80); do
  [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break
  sleep 3
done
sleep 8
adb install -r wavy.apk | tail -1
for pm in POST_NOTIFICATIONS BLUETOOTH_CONNECT RECORD_AUDIO; do adb shell pm grant $P android.permission.$pm 2>/dev/null; done
adb shell settings put global wavy_ci_demo 1
adb shell cmd statusbar collapse

for SZ in 588x1280 1280x800; do
  adb shell wm size $SZ >/dev/null 2>&1; adb shell wm density reset >/dev/null 2>&1; sleep 4
  adb shell am force-stop $P >/dev/null 2>&1; sleep 2
  adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  sleep 10
  adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS" >/dev/null 2>&1
  sleep 25
  adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route main >/dev/null 2>&1
  sleep 8
  # the update dialog can sit over the home screen: dismiss it so the bar underneath is measurable
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
  adb shell cat /sdcard/u.xml > /tmp/u.xml 2>/dev/null
  XY=$(python3 .github/demo/tap.py "Later" 2>/dev/null)
  if [ -n "$XY" ]; then adb shell input tap $XY; elif grep -q 'Update available' /tmp/u.xml 2>/dev/null; then adb shell input keyevent 4; fi
  sleep 4
  # never measure a screen the app is not on: say so instead of guessing
  adb shell dumpsys window 2>/dev/null | grep -a 'mCurrentFocus' | tail -1 > "dumps-nav/focus_$SZ.txt"
  adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route main >/dev/null 2>&1
  sleep 3
  snap "n1_home_$SZ"
  dump "home_$SZ"
  adb shell dumpsys window 2>/dev/null | grep -aE "mFrame=|NavigationBar" | head -20 > "dumps-nav/windows_$SZ.txt"
  adb shell wm size >> "dumps-nav/windows_$SZ.txt" 2>&1
  # the numbers that matter, read out of the dump
  python3 - "$SZ" <<'PY' >> dumps-nav/bounds.txt 2>&1
import re, sys, xml.etree.ElementTree as ET
size = sys.argv[1]
path = f"dumps-nav/home_{size}.xml"
try:
    root = ET.fromstring(open(path, encoding="utf-8", errors="replace").read())
except Exception as e:
    print(size, "PARSE FAIL", e); sys.exit()
print("== " + size)
for node in root.iter("node"):
    label = (node.get("text") or node.get("content-desc") or "").strip()
    if label in ("Home", "Search", "Music", "Your Library", "All", "Chunnari Chunnari - Let's go"):
        print(f"  {label!r} bounds={node.get('bounds')}")
PY
  echo "done $SZ" >> dumps-nav/ran.txt
done
adb shell wm size reset >/dev/null 2>&1; adb shell wm density reset >/dev/null 2>&1
cat dumps-nav/bounds.txt 2>/dev/null
