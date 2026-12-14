#!/bin/bash
# P0: does a normal song play at all? Install, open, tap the first song, read the player log.
set -u
mkdir -p dumps-play
P=com.wavy.app
adb install -r -g wavy.apk 2>&1 | tail -1
for pm in POST_NOTIFICATIONS BLUETOOTH_CONNECT RECORD_AUDIO; do adb shell pm grant $P android.permission.$pm 2>/dev/null; done
adb shell settings put global wavy_ci_demo 1 >/dev/null 2>&1
adb shell cmd statusbar collapse >/dev/null 2>&1
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 12
tapq(){ c=$(python3 .github/demo/ui.py find "$1") && { adb shell input tap $c; return 0; }; return 1; }
tapq 'Continue with Enhanced'; sleep 4
tapq '^Get Started$'; sleep 6
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS" >/dev/null 2>&1
sleep 18
for try in 1 2 3; do
  if python3 .github/demo/ui.py find 'Continue with Google' >/dev/null 2>&1; then
    adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS" >/dev/null 2>&1; sleep 14
  else break; fi
done
for k in $(seq 1 12); do
  sleep 3
  tapq '^(Hindi|Punjabi|English)$'; tapq '^(Hindi|Punjabi|English)$' >/dev/null
  tapq '^(Get started|Let.s go|Start listening|Done|Finish|Continue|Next|Skip|Allow|OK|Create)' || break
done
sleep 6; for i in 1 2 3; do tapq 'Keep on' && break; sleep 2; done; sleep 2
for i in 1 2 3; do tapq '^Later$' && { sleep 3; break; }; sleep 2; done
sleep 4
adb logcat -c
adb exec-out screencap -p > dumps-play/play_0_home.png
# the first song tile on Home is the big pink play button area; tap the first "Fast picks" row instead
python3 .github/demo/ui.py find '^DIL DOOBA$' > /tmp/c1 2>/dev/null && adb shell input tap $(cat /tmp/c1) || adb shell input tap 200 900
sleep 10
adb exec-out screencap -p > dumps-play/play_1_after_tap.png
adb logcat -d | grep -aE "WavyPlay|WavySet|ExoPlayer|MediaCodec|PlaybackException|InnerTube|NewPipe|AudioTrack|AndroidRuntime" | tail -200 > dumps-play/play_log.txt
adb shell dumpsys media_session | grep -aE "state=|package=$P" | head -20 >> dumps-play/play_log.txt
adb shell dumpsys audio | grep -aE "players|AudioPlaybackConfiguration" | head -10 >> dumps-play/play_log.txt
echo "--- done"
