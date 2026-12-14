#!/bin/bash
# Audible proof: two real tones through the real decks and the real blend, with the phone's own report captured.
mkdir -p dumps-audio
P=com.wavy.app
adb install -r wavy.apk | tail -1
for pm in POST_NOTIFICATIONS BLUETOOTH_CONNECT; do adb shell pm grant $P android.permission.$pm 2>/dev/null; done
adb shell settings put global wavy_ci_demo 1
adb shell cmd statusbar collapse
adb shell input keyevent 25; adb shell input keyevent 24; adb shell input keyevent 24; adb shell input keyevent 24
sleep 8
adb shell am force-stop $P; sleep 2
adb logcat -c
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_deck_audio >/dev/null 2>&1
sleep 75
adb exec-out screencap -p > dumps-audio/during.png
adb logcat -d > dumps-audio/logcat.txt 2>&1
{
  echo "== audio lines"; grep -a WavyAudio dumps-audio/logcat.txt | head -80
  echo "== playing lines with musicActive=true"; grep -a WavyAudio dumps-audio/logcat.txt | grep -ac "musicActive=true" || true
  echo "== lines at full volume while playing"; grep -a WavyAudio dumps-audio/logcat.txt | grep -ac "playing=true vol=1.0" || true
  echo "== lines playing below full volume"; grep -a WavyAudio dumps-audio/logcat.txt | grep -a "playing=true" | grep -ac "vol=0" || true
  echo "== blend log"; grep -a "WavySet : crossfade\|blend done\|WavyBlend" dumps-audio/logcat.txt | head -10 || true
  echo "== fatal"; grep -ac "FATAL EXCEPTION" dumps-audio/logcat.txt || true
} > dumps-audio/summary.txt
