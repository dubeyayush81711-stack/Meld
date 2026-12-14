#!/bin/bash
# The four screens Main photographed, on a tablet profile, signed in on a fresh session.
mkdir -p dumps-fix
P=com.wavy.app
snap(){ adb exec-out screencap -p > dumps-fix/$1.png; }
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
sleep 30
snap x1_home_30s
sleep 30
snap x2_home_60s
# a cold start must land on Home, never in the builder
adb shell am force-stop $P; sleep 3
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 25
snap x2b_cold_start
python3 .github/demo/ui.py find 'What kind|Set up|Ready to build' >/dev/null 2>&1 && echo "cold start opened the builder (BAD)" > dumps-fix/coldstart.txt || echo "cold start landed outside the builder (OK)" > dumps-fix/coldstart.txt
nav 3; sleep 8; snap x3_search_browse
nav 5; sleep 20; snap x4_music
# Home again, at the very end, once the shelves have resolved: wait until the cards are actually on screen
nav 1; sleep 6
for i in $(seq 1 12); do python3 .github/demo/ui.py find 'By language' >/dev/null 2>&1 && break; sleep 10; done
snap x9_home_later
# the builder step that rendered blank for Bhojpuri
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_kind --es demo_lang bhojpuri >/dev/null 2>&1
sleep 20
snap x5_kind_bhojpuri
# what analysing a long track costs the heap (the OOM that broke his phone)
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_mix >/dev/null 2>&1
sleep 40
snap x5b_mix_probe
# a real tone through the real decks, so a track is proven to start and be heard at volume 1.0
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_deck_audio >/dev/null 2>&1
sleep 20
snap x6_deck_playing
# tapping the track that is playing opens the full player on it
dims=$(adb shell wm size | tail -1 | grep -oE '[0-9]+x[0-9]+'); W=${dims%x*}; H=${dims#*x}
tap $((W / 2)) $((H * 35 / 100)); sleep 6
snap x7_full_player
python3 .github/demo/ui.py find '^PLAYING$' >/dev/null 2>&1 && echo "full player opened: yes" > dumps-fix/fullplayer.txt || echo "full player opened: no" > dumps-fix/fullplayer.txt
# leaving the full player must keep the set reachable from Home
adb shell input keyevent 4; sleep 4
snap x8_after_back
python3 .github/demo/ui.py find 'SET ·|SET . PLAYING' >/dev/null 2>&1 && echo "set bar on Home: yes" > dumps-fix/setbar.txt || echo "set bar on Home: no" > dumps-fix/setbar.txt
# and once more after everything else, so the settled numbers are on a screenshot
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route main >/dev/null 2>&1
sleep 8
nav 1; sleep 6
for i in $(seq 1 12); do python3 .github/demo/ui.py find 'By language' >/dev/null 2>&1 && break; sleep 10; done
snap x10_home_settled
# the battery rule: pause, wait past the grace period, and prove the service left
adb shell input keyevent 87 >/dev/null 2>&1; sleep 2
adb shell input keyevent 85 >/dev/null 2>&1
sleep 60
adb shell dumpsys activity services com.wavy.app > dumps-fix/services.txt 2>&1
adb shell dumpsys notification --noredact > dumps-fix/notif.txt 2>&1
adb shell cmd statusbar expand-notifications >/dev/null 2>&1; sleep 4
snap x11_shade
adb shell cmd statusbar collapse >/dev/null 2>&1
adb logcat -d > dumps-fix/logcat.txt 2>&1
{
  echo "== kind step"; grep -a "ci kind step opened" dumps-fix/logcat.txt | tail -2
  echo "== home feed deadline hits"; grep -ac "home feed gave no answer" dumps-fix/logcat.txt
  echo "== browse failures"; grep -a "language_tiles" dumps-fix/logcat.txt | tail -3
  echo "== full player"; cat dumps-fix/fullplayer.txt 2>/dev/null
  echo "== cold start"; cat dumps-fix/coldstart.txt 2>/dev/null
  echo "== set bar"; cat dumps-fix/setbar.txt 2>/dev/null
  echo "== idle stop"; grep -a "WavyIdle" dumps-fix/logcat.txt | tail -6
  echo "== service after idle"; grep -aE "MusicService|ServiceRecord" dumps-fix/services.txt | head -6
  echo "== notification label"; grep -aE "pkg=com.wavy.app|android.title=|channel" dumps-fix/notif.txt | head -10
  echo "== pool cards"; grep -a "WavyPool" dumps-fix/logcat.txt | tail -12
  echo "== analyser memory"; grep -a "WavyMix" dumps-fix/logcat.txt | tail -6
  echo "== deck audio"; grep -a "WavyAudio" dumps-fix/logcat.txt | tail -6
  echo "== volume"; grep -a "WavyVol" dumps-fix/logcat.txt | tail -4
  echo "== crashes"; grep -ac "FATAL EXCEPTION" dumps-fix/logcat.txt
  echo "== anr"; grep -ac "ANR in" dumps-fix/logcat.txt
} > dumps-fix/summary.txt
cat dumps-fix/summary.txt
