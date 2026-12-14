#!/bin/bash
# The three screens Main photographed on his tablet: Home, Search, Music. Signed in, on the final APK.
mkdir -p dumps-feed
P=com.wavy.app
snap(){ adb exec-out screencap -p > dumps-feed/$1.png; }
tap(){ adb shell input tap $1 $2; }
nav(){ dims=$(adb shell wm size | tail -1 | grep -oE '[0-9]+x[0-9]+'); W=${dims%x*}; H=${dims#*x}; tap $((W * $1 / 8)) $((H - W * 200 / 1000)); sleep 3; }
adb install -r wavy.apk | tail -1
for pm in POST_NOTIFICATIONS BLUETOOTH_CONNECT; do adb shell pm grant $P android.permission.$pm 2>/dev/null; done
adb shell settings put global wavy_ci_demo 1
adb shell cmd statusbar collapse
adb logcat -c
sleep 10
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 12
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS" >/dev/null 2>&1
sleep 35
snap f1_home_35s
sleep 40
snap f2_home_75s
nav 3; sleep 6; snap f3_search
c=$(python3 .github/demo/ui.py edit 0) && { tap $c; adb shell input text "kesariya"; adb shell input keyevent 66; }
sleep 12; snap f4_search_results
nav 5; sleep 12; snap f5_music_12s
sleep 45; snap f6_music_57s
nav 1; sleep 8; snap f7_home_again
adb logcat -d > dumps-feed/logcat.txt 2>&1
{
  echo "== app errors reported by the app"; grep -a "WavyErr\|ErrorLog" dumps-feed/logcat.txt | tail -20
  echo "== http failures"; grep -a "HTTP [45]" dumps-feed/logcat.txt | tail -20
  echo "== forbidden"; grep -ac "forbidden" dumps-feed/logcat.txt
  echo "== feed lines"; grep -a "WavyFeed\|feed " dumps-feed/logcat.txt | tail -10
  echo "== crashes"; grep -ac "FATAL EXCEPTION" dumps-feed/logcat.txt
  echo "== anr"; grep -ac "ANR in" dumps-feed/logcat.txt
} > dumps-feed/summary.txt
cat dumps-feed/summary.txt
