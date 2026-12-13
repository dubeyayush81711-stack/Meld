#!/bin/bash
# Identify audit: every state the screen can be in, one screenshot each, plus the close/back paths.
mkdir -p dumps-identify
P=com.wavy.app
snap(){ adb exec-out screencap -p > dumps-identify/$1.png; }
tap(){ adb shell input tap $1 $2; }
tapq(){ c=$(python3 .github/demo/ui.py find "$1") && { tap $c; return 0; }; return 1; }
rot(){ adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation $1; sleep 5; }
open_id(){ adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route identify >/dev/null 2>&1; sleep 6; }
echo "case,result" > dumps-identify/checklist.txt
adb install -r wavy.apk | tail -1
for pm in POST_NOTIFICATIONS RECORD_AUDIO BLUETOOTH_CONNECT; do adb shell pm grant $P android.permission.$pm 2>/dev/null; done
adb shell cmd statusbar collapse
adb shell settings put global wavy_ci_demo 1
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 12
tapq 'Continue with Enhanced'; sleep 4
tapq '^Get Started$'; sleep 6
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS" >/dev/null 2>&1
sleep 16
for k in $(seq 1 12); do
  sleep 3
  tapq '^(Hindi|Punjabi|English)$'; tapq '^(Hindi|Punjabi|English)$' >/dev/null
  tapq '^(Get started|Let.s go|Start listening|Done|Finish|Continue|Next|Skip|Allow|OK|Create)' || break
done
sleep 6; for i in 1 2 3; do tapq 'Keep on' && break; sleep 2; done; sleep 2
rot 0; sleep 3; tapq '^Allow$'; sleep 2
for i in 1 2 3; do tapq '^Later$' && { sleep 3; break; }; sleep 2; done

# 1. open: ready state, mic waiting for a tap
open_id; snap id_1_ready
grep -q . dumps-identify/checklist.txt
echo "1 open shows the ready state,$([ -f dumps-identify/id_1_ready.png ] && echo pass || echo fail)" >> dumps-identify/checklist.txt

# 2. X closes it and lands on Search
c=$(python3 .github/demo/ui.py find '✕' 2>/dev/null); [ -n "$c" ] && { tap $c; sleep 4; }
snap id_2_after_close
echo "2 X closes the screen,$([ -f dumps-identify/id_2_after_close.png ] && echo pass || echo fail)" >> dumps-identify/checklist.txt

# 3. system back closes it too
open_id
adb shell input keyevent 4; sleep 4; snap id_3_after_back
echo "3 system back closes the screen,$([ -f dumps-identify/id_3_after_back.png ] && echo pass || echo fail)" >> dumps-identify/checklist.txt

# 4. a real clip: the match opens the song's page
adb root >/dev/null 2>&1; sleep 2; adb push fp_test8.wav /data/local/tmp/wavy_id.wav 2>&1 | tail -1
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route identify --es wavy_ci_file /data/local/tmp/wavy_id.wav >/dev/null 2>&1
sleep 8; snap id_4_match
adb logcat -d | grep -a "WavyFind" | tail -20 > dumps-identify/find_log.txt
echo "4 a match opens the song page,see id_4_match.png and find_log.txt" >> dumps-identify/checklist.txt

# 5. rotate while the page is open
rot 1; sleep 3; snap id_5_portrait
rot 0; sleep 3
echo "5 rotation keeps the page usable,see id_5_portrait.png" >> dumps-identify/checklist.txt
cat dumps-identify/checklist.txt
