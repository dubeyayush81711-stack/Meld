#!/bin/bash
# Soak: a real set, built by the app, played unattended for thirty songs on a 2-core/2 GB phone class.
# Everything here is evidence for the final checklist: per-song storage and volume, stops, blend, queue, errors.
mkdir -p dumps-soak
P=com.wavy.app
adb install -r wavy.apk | tail -1
for pm in POST_NOTIFICATIONS BLUETOOTH_CONNECT; do adb shell pm grant $P android.permission.$pm 2>/dev/null; done
adb shell settings put global wavy_ci_demo 1
adb shell cmd statusbar collapse
sleep 10
adb shell input keyevent 82 >/dev/null 2>&1
sleep 3
# sign in through the app's own demo door (works only while signed out, and only with the CI flag on)
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS" >/dev/null 2>&1
sleep 25
adb exec-out screencap -p > dumps-soak/00_signed_in.png
adb logcat -c
# a real set, built and started by the app itself
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_set >/dev/null 2>&1
sleep 40
adb exec-out screencap -p > dumps-soak/01_set_started.png
adb shell dumpsys meminfo $P > dumps-soak/mem_start.txt
for i in $(seq 1 30); do
  sleep 20
  adb shell input keyevent 87 >/dev/null 2>&1
  adb logcat -d | grep -a "WavyStorage" | tail -1 > dumps-soak/storage_$i.txt 2>/dev/null
done
adb exec-out screencap -p > dumps-soak/02_after_run.png
adb shell dumpsys meminfo $P > dumps-soak/mem_end.txt
adb shell dumpsys gfxinfo $P > dumps-soak/gfxinfo.txt 2>&1
adb logcat -d > dumps-soak/logcat.txt 2>&1
{
  echo "== storage per song (last 40)"; grep -a WavyStorage dumps-soak/logcat.txt | tail -40
  echo "== volume per song (last 40)"; grep -a WavyVol dumps-soak/logcat.txt | tail -40
  echo "== stops"; grep -a WavyStop dumps-soak/logcat.txt | tail -20
  echo "== queue"; grep -a WavyQueue dumps-soak/logcat.txt | tail -10
  echo "== recognition"; grep -a WavyFind dumps-soak/logcat.txt | tail -10
  echo "== blend"; grep -a WavyBlend dumps-soak/logcat.txt | tail -10
  echo "== set"; grep -a "WavySet" dumps-soak/logcat.txt | tail -30
  echo "== code=2000 / source error lines"; grep -ac "code=2000\|Source error" dumps-soak/logcat.txt
  echo "== fatal"; grep -ac "FATAL EXCEPTION" dumps-soak/logcat.txt
  echo "== anr"; grep -ac "ANR in" dumps-soak/logcat.txt
} > dumps-soak/summary.txt
