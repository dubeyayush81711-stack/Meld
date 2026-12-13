#!/bin/bash
# Final proof run: remix screens (landscape + portrait), the bottom bar in portrait, and the Music feed paging.
mkdir -p dumps-final
P=com.wavy.app
snap(){ adb exec-out screencap -p > dumps-final/$1.png; }
tap(){ adb shell input tap $1 $2; }
tapq(){ c=$(python3 .github/demo/ui.py find "$1") && { tap $c; return 0; }; return 1; }
tapt(){ for i in 1 2 3 4 5 6; do c=$(python3 .github/demo/ui.py find "$1") && { tap $c; return 0; }; sleep 2; done; echo "NOT FOUND $1"; return 1; }
rot(){ adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation $1; sleep 5; }
dims(){ adb shell wm size | tail -1 | grep -oE '[0-9]+x[0-9]+'; }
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
for k in $(seq 1 12); do
  sleep 3
  tapq '^(Hindi|Punjabi|English)$'; tapq '^(Hindi|Punjabi|English)$' >/dev/null
  tapq '^(Get started|Let.s go|Start listening|Done|Finish|Continue|Next|Skip|Allow|OK|Create)' || break
done
sleep 6; for i in 1 2 3; do tapq 'Keep on' && break; sleep 2; done; sleep 2
rot 0; sleep 3; tapq '^Allow$'; sleep 2
for i in 1 2 3; do tapq '^Later$' && { sleep 3; break; }; sleep 2; done
# ---- the drawer (Build a set sits under Listen together) and the profile card, in landscape
tapq '^Home$' || true; sleep 3
c=$(python3 .github/demo/ui.py find '^D$' 2>/dev/null) || c=$(python3 .github/demo/ui.py find 'View profile' 2>/dev/null)
[ -n "$c" ] && { tap $c; sleep 5; snap final_drawer; }
c=$(python3 .github/demo/ui.py find 'View profile' 2>/dev/null)
[ -n "$c" ] && { tap $c; sleep 7; snap final_profile_land; adb shell input keyevent 4; sleep 3; }
[ -z "$c" ] && { adb shell input keyevent 4; sleep 2; }
# ---- portrait: the bottom bar instead of the rail
rot 1; sleep 4; snap final_portrait_home
rot 0; sleep 3
# ---- the Music feed: open it from the navigation, then swipe deep and let the log show each appended page
# the rail's Music item by its own position: a text search matches the "Music" chip on Home instead
adb shell input tap 50 205; sleep 10; snap final_music_1
d=$(dims); W=${d%x*}; H=${d#*x}
for i in $(seq 1 90); do adb shell input swipe $((W/2)) $((H*3/4)) $((W/2)) $((H/4)) 200; sleep 0.7; done
sleep 5; snap final_music_deep
adb logcat -d | grep -a "WavyFeed" | tail -40 > dumps-final/feed_pages.txt
grep -c 'page got=' dumps-final/feed_pages.txt | sed 's/^/pages logged: /' >> dumps-final/feed_pages.txt
