#!/bin/bash
# Fast probe: only the two features that still need device proof - song recognition and remix export.
# Same phone class as Ayush's tablet (2 cores, 2 GB, API 30).
mkdir -p dumps-probe
P=com.wavy.app
snap(){ adb exec-out screencap -p > dumps-probe/$1.png; }
tapt(){ for i in 1 2 3 4 5 6; do c=$(python3 .github/demo/ui.py find "$1") && { adb shell input tap $c; return 0; }; sleep 2; done; echo "NOT FOUND $1"; return 1; }
adb install -r wavy.apk | tail -1
for pm in POST_NOTIFICATIONS RECORD_AUDIO BLUETOOTH_CONNECT NEARBY_WIFI_DEVICES; do adb shell pm grant $P android.permission.$pm 2>/dev/null; done
adb shell settings put global wavy_ci_demo 1
adb shell cmd statusbar collapse
sleep 8
tapt '^Get Started$' >/dev/null 2>&1
sleep 6
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS" >/dev/null 2>&1
sleep 18
snap probe_home

# ---- recognition: a real recording through the app's own identify path ----
curl -sL "https://jzamdwqmvvywxcjwodwy.supabase.co/storage/v1/object/public/app/fp_test.wav" -o /tmp/wavy_id.wav 2>/dev/null
if [ -s /tmp/wavy_id.wav ]; then
  adb push /tmp/wavy_id.wav /sdcard/wavy_id.wav >/dev/null 2>&1
  adb shell am force-stop $P; sleep 2
  adb logcat -c
  adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route demo_identify --es wavy_id_file /sdcard/wavy_id.wav >/dev/null 2>&1
  sleep 45; snap probe_identify
  adb logcat -d | grep -aE "WavyFind|WavyNet|WavyGw" > dumps-probe/identify.txt
fi

# ---- remix: seed two real songs, tap Export where the button reports itself, read the saved file ----
adb shell am force-stop $P; sleep 2
adb logcat -c
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route demo_remix >/dev/null 2>&1
sleep 50; snap probe_remix
XY=$(adb logcat -d | grep -a "export center=" | tail -1 | sed 's/.*export center=//')
if [ -n "$XY" ]; then adb shell input tap ${XY%,*} ${XY#*,}; sleep 150; snap probe_export; fi
{ echo "== remix log"; adb logcat -d | grep -a "WavyRemix" | tail -12
  echo "== export tap"; echo "$XY"
  echo "== rendered files"; adb shell ls -l /sdcard/Android/data/$P/cache 2>/dev/null | tail -5
} > dumps-probe/remix.txt
adb logcat -d > dumps-probe/logcat.txt 2>/dev/null
