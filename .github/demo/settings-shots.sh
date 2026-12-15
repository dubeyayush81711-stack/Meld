#!/bin/bash
# Settings and recognition, photographed on the emulator at his tablet size, from the real build.
# Nothing here decides anything: it opens each screen and takes a picture of it.
mkdir -p dumps-shots
P=com.wavy.app
snap(){ adb exec-out screencap -p > dumps-shots/$1.png; }
tap(){ adb shell input tap $1 $2; }
waitfor(){ for i in $(seq 1 $2); do python3 .github/demo/ui.py find "$1" >/dev/null 2>&1 && return 0; sleep 2; done; return 1; }

# the emulator boots after the script starts: wait for it, or every command lands on an offline device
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
# his tablet's shape, landscape
adb shell wm size 1280x800 >/dev/null 2>&1; adb shell wm density reset >/dev/null 2>&1; sleep 4

# ---- the Settings hub
adb shell am force-stop $P >/dev/null 2>&1; sleep 2
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route settings >/dev/null 2>&1
sleep 8
snap s1_hub_top
adb logcat -d 2>/dev/null | grep -a "WavySettings" | tail -5 > dumps-shots/settings_log.txt
adb shell uiautomator dump /sdcard/s.xml >/dev/null 2>&1; adb exec-out cat /sdcard/s.xml > dumps-shots/hub_ui.xml
python3 .github/demo/ui.py dumpcards >/dev/null 2>&1 || true
# the whole hub, in two pictures, so nothing is missed below the fold
adb shell input swipe 640 640 640 240 400 >/dev/null 2>&1; sleep 2
snap s2_hub_middle
adb shell input swipe 640 640 640 240 400 >/dev/null 2>&1; sleep 2
snap s3_hub_bottom
adb shell input swipe 640 240 640 700 400 >/dev/null 2>&1; sleep 1
adb shell input swipe 640 240 640 700 400 >/dev/null 2>&1; sleep 2

# ---- every sub-page, by its own name on the hub
for NAME in "Appearance" "Content" "Player and audio" "Lyrics" "Sound profiles" "Privacy" "Storage" "Backup and restore" "Updates" "Supported links" "About and support" "Advanced options" "Diagnostics" "Account"; do
  SAFE=$(echo "$NAME" | tr ' ' '_' | tr -cd 'A-Za-z0-9_')
  POS=$(python3 .github/demo/ui.py find "^$NAME\$" 2>/dev/null)
  if [ -z "$POS" ]; then
    # it may be below the fold: scroll down a little and look again
    for k in 1 2 3; do
      adb shell input swipe 640 600 640 300 300 >/dev/null 2>&1; sleep 1
      POS=$(python3 .github/demo/ui.py find "^$NAME\$" 2>/dev/null)
      [ -n "$POS" ] && break
    done
  fi
  if [ -n "$POS" ]; then
    adb shell input tap $POS; sleep 5
    snap "s10_$SAFE"
    adb shell uiautomator dump /sdcard/p.xml >/dev/null 2>&1; adb exec-out cat /sdcard/p.xml > "dumps-shots/page_$SAFE.xml"
    echo "opened $NAME at $POS" >> dumps-shots/opened.txt
    adb shell input keyevent 4; sleep 3
  else
    echo "not found on the hub: $NAME" >> dumps-shots/opened.txt
  fi
done
# the settings search field, with something typed into it
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route settings >/dev/null 2>&1
sleep 5
SEARCH=$(python3 .github/demo/ui.py find '^Search settings$' 2>/dev/null)
if [ -n "$SEARCH" ]; then
  adb shell input tap $SEARCH; sleep 2; adb shell input text "lyrics"; sleep 4; snap s20_settings_search
fi

# ---- recognition: the search screen with the microphone in the field, and the listening screen
adb shell am force-stop $P >/dev/null 2>&1; sleep 2
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route search >/dev/null 2>&1
sleep 8
snap r1_search_with_mic
adb shell uiautomator dump /sdcard/r.xml >/dev/null 2>&1; adb exec-out cat /sdcard/r.xml > dumps-shots/search_ui.xml
adb shell am force-stop $P >/dev/null 2>&1; sleep 2
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route identify >/dev/null 2>&1
sleep 8
snap r2_identify_listening
adb shell uiautomator dump /sdcard/i.xml >/dev/null 2>&1; adb exec-out cat /sdcard/i.xml > dumps-shots/identify_ui.xml
adb logcat -d 2>/dev/null | grep -aE "WavyRecog|Recognition" | tail -10 > dumps-shots/recognition_log.txt

adb shell wm size reset >/dev/null 2>&1; adb shell wm density reset >/dev/null 2>&1
{ echo "== settings pages opened"; cat dumps-shots/opened.txt 2>/dev/null
  echo "== crashes"; adb logcat -d 2>/dev/null | grep -ac "FATAL EXCEPTION"
} > dumps-shots/summary.txt
