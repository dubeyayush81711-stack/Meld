#!/bin/bash
# Settings and recognition, photographed on the emulator at his tablet size, from the real build.
# Nothing here decides anything: it opens each screen and takes a picture of it.
mkdir -p dumps-shots
P=com.wavy.app
snap(){ adb exec-out screencap -p > dumps-shots/$1.png; }
dump(){ adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > /tmp/u.xml 2>/dev/null; }
# the reason a row is not found has to be visible, not swallowed
findpos(){ dump; python3 .github/demo/tap.py "$1" 2>>dumps-shots/tap_err.txt; }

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
adb shell wm size 1280x800 >/dev/null 2>&1; adb shell wm density reset >/dev/null 2>&1; sleep 4

# first launch lands on the welcome screen: sign in the demo account the way the probe does, then go to Settings
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 12
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS" >/dev/null 2>&1
sleep 30
snap s0_after_login

# ---- the Settings hub
adb shell am force-stop $P >/dev/null 2>&1; sleep 2
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route settings >/dev/null 2>&1
sleep 10
snap s1_hub_top
dump; adb exec-out cat /sdcard/u.xml > dumps-shots/hub_ui.xml
adb shell input swipe 640 620 640 220 400 >/dev/null 2>&1; sleep 2
snap s2_hub_middle
adb shell input swipe 640 620 640 220 400 >/dev/null 2>&1; sleep 2
snap s3_hub_bottom
# all the way to the end: the last row must sit fully above the bar with a gap under it
for k in 1 2 3 4 5 6 7 8; do adb shell input swipe 640 600 640 200 250 >/dev/null 2>&1; sleep 1; done
sleep 2
snap s4_hub_end

# ---- every sub-page, opened from the top of the hub each time, by its own name
for NAME in "Appearance" "Content" "Player and audio" "Lyrics" "Sound profiles" "Privacy" "Storage" "Backup and restore" "Updates" "Supported links" "About and support" "Advanced options" "Diagnostics" "Account"; do
  SAFE=$(echo "$NAME" | tr ' ' '_' | tr -cd 'A-Za-z0-9_')
  adb shell am force-stop $P >/dev/null 2>&1; sleep 2
  adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route settings >/dev/null 2>&1
  sleep 7
  POS=$(findpos "$NAME")
  if [ -z "$POS" ]; then
    # the hub is long: keep scrolling until the row shows up, or give up after ten tries
    for k in $(seq 1 10); do
      adb shell input swipe 640 620 640 240 300 >/dev/null 2>&1; sleep 1
      POS=$(findpos "$NAME")
      [ -n "$POS" ] && break
    done
  fi
  if [ -n "$POS" ]; then
    adb shell input tap $POS; sleep 6
    snap "s10_$SAFE"
    dump; adb exec-out cat /sdcard/u.xml > "dumps-shots/page_$SAFE.xml"
    echo "opened $NAME at $POS" >> dumps-shots/opened.txt
  else
    echo "not found on the hub: $NAME" >> dumps-shots/opened.txt
  fi
done

# the settings search field, with something typed into it
adb shell am force-stop $P >/dev/null 2>&1; sleep 2
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route settings >/dev/null 2>&1
sleep 7
S=$(findpos "Search settings")
if [ -n "$S" ]; then adb shell input tap $S; sleep 2; adb shell input text "lyrics"; sleep 4; snap s20_settings_search; fi

# ---- does the app window itself end above the navigation bar, or does it run under it?
adb shell wm size > dumps-shots/wm_size.txt 2>&1
adb shell dumpsys window windows 2>/dev/null | grep -aE "Window \{|mFrame=|NavigationBar|navigationBar" | head -40 > dumps-shots/window_frames.txt
adb shell dumpsys window 2>/dev/null | grep -aE "mStableInsets|mContentInsets|mFrame" | head -20 >> dumps-shots/window_frames.txt

# ---- the other top-level screens, to check the system bars are consumed everywhere
adb shell am force-stop $P >/dev/null 2>&1; sleep 2
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route main >/dev/null 2>&1
sleep 9
snap t1_home
L=$(findpos "Library")
if [ -n "$L" ]; then adb shell input tap $L; sleep 6; snap t2_library; else echo "Library tab not found" >> dumps-shots/opened.txt; fi
adb shell am force-stop $P >/dev/null 2>&1; sleep 2
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_bigplayer >/dev/null 2>&1
sleep 10
snap t3_player
dump; adb exec-out cat /sdcard/u.xml > dumps-shots/player_ui.xml

# ---- the party player with nothing queued: its header must not claim to be playing
adb shell am force-stop $P >/dev/null 2>&1; sleep 2
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route party >/dev/null 2>&1
sleep 8
snap t4_party_empty

# ---- a real track playing, then the player, so the header can be seen saying the right thing
adb shell am force-stop $P >/dev/null 2>&1; sleep 3
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_play --es demo_q "Kesariya Arijit Singh" >/dev/null 2>&1
sleep 22
snap t5_playing
dump; adb exec-out cat /sdcard/u.xml > dumps-shots/playing_ui.xml
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_bigplayer >/dev/null 2>&1
sleep 8
snap t6_player_with_track

# ---- recognition: the search screen with the microphone in the field, and the listening screen
adb shell am force-stop $P >/dev/null 2>&1; sleep 2
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route search >/dev/null 2>&1
sleep 9
snap r1_search_with_mic
dump; adb exec-out cat /sdcard/u.xml > dumps-shots/search_ui.xml
adb shell am force-stop $P >/dev/null 2>&1; sleep 2
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route identify >/dev/null 2>&1
sleep 10
snap r2_identify_listening
dump; adb exec-out cat /sdcard/u.xml > dumps-shots/identify_ui.xml
adb logcat -d 2>/dev/null | grep -aE "WavyRecog|Recognition|Shazam" | tail -12 > dumps-shots/recognition_log.txt
adb logcat -d 2>/dev/null | grep -ac "FATAL EXCEPTION" > dumps-shots/crashes.txt

adb shell wm size reset >/dev/null 2>&1; adb shell wm density reset >/dev/null 2>&1
cat dumps-shots/opened.txt > dumps-shots/summary.txt 2>/dev/null
echo "shots done" >> dumps-shots/summary.txt
