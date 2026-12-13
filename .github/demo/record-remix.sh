#!/bin/bash
# usage: record-remix.sh (needs DEMO_EMAIL, DEMO_PASS). Runs inside a tablet emulator (pixel_c).
# Signs in, then captures the Remix studio: the editor with real songs and their waves, the add-songs
# sheet, a hook set by Auto hook, and the play/export row. Never fails the job.
mkdir -p dumps-remix
P=com.wavy.app
snap(){ adb exec-out screencap -p > dumps-remix/$1.png; adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb exec-out cat /sdcard/u.xml > dumps-remix/$1.xml 2>/dev/null; }
tap(){ adb shell input tap $1 $2; }
tapq(){ c=$(python3 .github/demo/ui.py find "$1") && { tap $c; return 0; }; return 1; }
tapt(){ for i in 1 2 3 4 5 6; do c=$(python3 .github/demo/ui.py find "$1") && { tap $c; return 0; }; sleep 2; done; echo "NOT FOUND $1"; return 1; }
rot(){ adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation $1; sleep 5; }
adb install -r wavy.apk | tail -1
for pm in POST_NOTIFICATIONS BLUETOOTH_CONNECT BLUETOOTH_SCAN NEARBY_WIFI_DEVICES RECORD_AUDIO; do adb shell pm grant $P android.permission.$pm 2>/dev/null; done
adb shell cmd statusbar collapse
adb shell settings put global wavy_ci_demo 1
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 12
tapq 'Continue with Enhanced'; sleep 4
tapq '^Get Started$'; sleep 6
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS"
sleep 16
for try in 1 2 3; do
  if python3 .github/demo/ui.py find 'Continue with Google' >/dev/null 2>&1; then
    adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS"; sleep 14
  else break; fi
done
c=$(python3 .github/demo/ui.py find 'Accept & continue' 2>/dev/null) && { tap $c; sleep 3; adb shell input keyevent 4; sleep 2; }
# onboarding: pick a language, step through, keep the defaults
for k in $(seq 1 12); do
  sleep 3
  tapq '^(Hindi|Punjabi|English)$'; tapq '^(Hindi|Punjabi|English)$' >/dev/null
  tapq '^(Get started|Let.s go|Start listening|Done|Finish|Continue|Next|Skip|Allow|OK|Create)' || break
done
sleep 6
for i in 1 2 3; do tapq 'Keep on' && break; sleep 2; done
sleep 2
# pixel_c is landscape-native: rotation 1 is its portrait, so 0 is the tablet landscape Ayush uses
rot 0; sleep 3; tapq '^Allow$'; sleep 2
for i in 1 2 3; do tapq '^Later$' && { sleep 3; break; }; sleep 2; done
snap remix_0_before
# 1. two real songs seeded into the draft, editor open
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route demo_remix >/dev/null 2>&1
sleep 45; snap remix_1_editor
adb logcat -d | grep -a "WavyRemix" | tail -12 > dumps-remix/seed_log.txt
# 2. the add-songs sheet (which playlists it offers)
tapq '^Add songs$' && { sleep 8; snap remix_2_addsongs; tapq '^Close$'; sleep 3; }
# 3. Auto hook on the first song: the wave gets a start and an end
tapq '^Auto hook$' && { sleep 20; snap remix_3_autohook; }
# 4. the row of actions that matters: Play mix and Export
snap remix_4_actions
# 5. portrait, so the same screen on a narrow tablet is on record too
rot 1; sleep 4; snap remix_5_portrait
rot 0; sleep 3
adb logcat -d | grep -a -iE "WavyRemix|remix" | tail -25 > dumps-remix/remix_log.txt
ls -la dumps-remix | head -30
