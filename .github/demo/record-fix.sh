#!/bin/bash
# The Home cards, the media notification and the battery rule, on the emulator, from the real build.
mkdir -p dumps-fix
P=com.wavy.app
snap(){ adb exec-out screencap -p > dumps-fix/$1.png; }
tap(){ adb shell input tap $1 $2; }
nav(){ dims=$(adb shell wm size | tail -1 | grep -oE '[0-9]+x[0-9]+'); W=${dims%x*}; H=${dims#*x}; tap $((W * $1 / 8)) $((H - W * 200 / 1000)); sleep 3; }
# wait for a text on screen, up to $2 seconds
waitfor(){ for i in $(seq 1 $2); do python3 .github/demo/ui.py find "$1" >/dev/null 2>&1 && return 0; sleep 2; done; return 1; }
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
# Home again: wait until the cards are actually on screen, however long the pool takes
nav 1; sleep 6
waitfor 'By language' 90
snap x9_home_later
# the label every notification and the shade header read: the installed app's own name
adb shell cmd package list packages >/dev/null 2>&1
adb shell dumpsys package $P > dumps-fix/pkg.txt 2>&1
# choose one language the way a person does, so the cards have something honest to build from
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_lang_save --es demo_lang hindi >/dev/null 2>&1
sleep 8
# out of the builder and back to Home: two backs, then the main route, then confirm Home is really in front
for k in 1 2 3; do adb shell input keyevent 4; sleep 2; python3 .github/demo/ui.py find 'What are we playing|What kind|Ready to build' >/dev/null 2>&1 || break; done
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route main >/dev/null 2>&1
sleep 6; nav 1; sleep 5
python3 .github/demo/ui.py find 'Home' >/dev/null 2>&1 || { adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity >/dev/null 2>&1; sleep 5; }
python3 .github/demo/ui.py find 'What are we playing' >/dev/null 2>&1 && echo "still in the builder after back (BAD)" > dumps-fix/builder_escape.txt || echo "left the builder (OK)" > dumps-fix/builder_escape.txt
waitfor 'By language' 120
# scroll down to the playlist cards and photograph them with the card names on screen
dims=$(adb shell wm size | tail -1 | grep -oE '[0-9]+x[0-9]+'); SW=${dims%x*}; SH=${dims#*x}
for k in 1 2 3 4 5 6; do
  python3 .github/demo/ui.py find 'By language' >/dev/null 2>&1 && break
  adb shell input swipe $((SW*6/10)) $((SH*8/10)) $((SW*6/10)) $((SH*3/10)) 400; sleep 2
done
adb shell input swipe $((SW*6/10)) $((SH*6/10)) $((SW*6/10)) $((SH*4/10)) 400; sleep 3
snap x9b_cards
python3 .github/demo/ui.py dumpcards >/dev/null 2>&1
adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb exec-out cat /sdcard/u.xml | grep -oE 'text="[^"]*songs[^"]*"' | head -24 > dumps-fix/card_counts.txt
# ---- playback: tap the first language card, which plays that card through the app's own player
python3 .github/demo/ui.py find '^Hindi$' > dumps-fix/tap.txt 2>/dev/null
if [ -s dumps-fix/tap.txt ]; then
  read -r TX TY < dumps-fix/tap.txt
  tap $TX $TY
  sleep 12
else
  echo "no Hindi card on screen" > dumps-fix/tap.txt
fi
snap x10_playing_card
# the notification the phone itself is showing, and its label
adb shell dumpsys notification --noredact > dumps-fix/notif.txt 2>&1
adb shell dumpsys media_session > dumps-fix/session.txt 2>&1
adb shell cmd statusbar expand-notifications >/dev/null 2>&1; sleep 4
snap x11_shade
adb shell cmd statusbar collapse >/dev/null 2>&1
# ---- portrait and landscape layout proof, at his tablet size and a phone's
for SZ in 768x1280 1080x1920 1280x800; do
  adb shell wm size $SZ >/dev/null 2>&1; adb shell wm density reset >/dev/null 2>&1; sleep 3
  # the language picker: every eligible tile must render, and NEXT must not cover one
  # a force-stop first, so the route really opens instead of the activity in front swallowing the intent
  adb shell am force-stop $P >/dev/null 2>&1; sleep 3
  adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route langpick >/dev/null 2>&1
  sleep 12
  snap "x20_picker_$SZ"
  adb logcat -d 2>/dev/null | grep -a "WavyPicker" | tail -8 > "dumps-fix/picker_heights_$SZ.txt"
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb exec-out cat /sdcard/u.xml | grep -oE 'text="(ANY LANGUAGE|HINDI|PUNJABI|BHOJPURI|HARYANVI|KANNADA|MALAYALAM|ENGLISH|NEXT)"' | sort -u | tr '\n' ' ' > "dumps-fix/picker_tiles_$SZ.txt"
  SW2=${SZ%x*}; SH2=${SZ#*x}
  adb shell input swipe $((SW2*5/10)) $((SH2*72/100)) $((SW2*5/10)) $((SH2*35/100)) 500 >/dev/null 2>&1; sleep 3
  snap "x20b_picker_scrolled_$SZ"
  adb shell uiautomator dump /sdcard/u2.xml >/dev/null 2>&1; adb exec-out cat /sdcard/u2.xml | grep -oE 'text="(ANY LANGUAGE|HINDI|PUNJABI|BHOJPURI|HARYANVI|KANNADA|MALAYALAM|ENGLISH|NEXT)"' | sort -u | tr '\n' ' ' > "dumps-fix/picker_tiles_scrolled_$SZ.txt"
  echo >> "dumps-fix/picker_tiles_scrolled_$SZ.txt"
  adb shell am force-stop $P >/dev/null 2>&1; sleep 2
  adb shell input keyevent 4; sleep 2
  # the full player for the song the set is on
  adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_bigplayer >/dev/null 2>&1
  sleep 6
  snap "x21_player_$SZ"
  adb shell input keyevent 4; sleep 2
  # the bottom bar only exists at phone widths: drag across it and catch the indicator between two tabs
  adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route main >/dev/null 2>&1
  sleep 5; nav 1; sleep 3
  W2=${SZ%x*}; H2=${SZ#*x}
  ( adb shell input swipe $((W2*28/100)) $((H2-70)) $((W2*72/100)) $((H2-70)) 1500 >/dev/null 2>&1 ) &
  sleep 0.7
  snap "x22_nav_middrag_$SZ"
  wait
  sleep 2
  snap "x23_nav_settled_$SZ"
done
adb shell wm size reset >/dev/null 2>&1; adb shell wm density reset >/dev/null 2>&1; sleep 3
# ---- a card tap must queue the card and start it: Old Bollywood, Party and Wedding
for CARD in "Hindi" "Old Bollywood" "Party" "Wedding"; do
  # leave whatever screen the last tap opened: the player and the sheet both sit over Home
  adb shell input keyevent 4; sleep 2; adb shell input keyevent 4; sleep 2
  adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route main >/dev/null 2>&1
  sleep 4; nav 1; sleep 3
  dims=$(adb shell wm size | tail -1 | grep -oE '[0-9]+x[0-9]+'); SW=${dims%x*}; SH=${dims#*x}
  for k in 1 2 3 4 5 6; do
    python3 .github/demo/ui.py find "By occasion" >/dev/null 2>&1 && break
    adb shell input swipe $((SW*6/10)) $((SH*8/10)) $((SW*6/10)) $((SH*3/10)) 400; sleep 2
  done
  POS=$(python3 .github/demo/ui.py find "^$CARD$" 2>/dev/null)
  if [ -n "$POS" ]; then
    adb shell input tap $POS
    sleep 7
    adb shell dumpsys media_session > "dumps-fix/session_card_${CARD// /_}.txt" 2>&1
    snap "x30_card_${CARD// /_}"
    adb logcat -d 2>/dev/null | grep -aE "WavyCard|WavyPlay:" | tail -10 > "dumps-fix/card_log_${CARD// /_}.txt"
    echo "tapped $CARD at $POS" >> dumps-fix/card_taps.txt
  else
    echo "card $CARD not on screen" >> dumps-fix/card_taps.txt
  fi
done
# ---- a search result row must play as well
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route search >/dev/null 2>&1
sleep 4
python3 .github/demo/ui.py find 'Search' >/dev/null 2>&1 && adb shell input tap $(python3 .github/demo/ui.py find 'Search') && sleep 2
adb shell input text "kesariya" >/dev/null 2>&1; sleep 6
ROW=$(python3 .github/demo/ui.py findtop 'Kesariya' 2>/dev/null)
if [ -n "$ROW" ]; then adb shell input tap $ROW; sleep 6; echo "tapped search row at $ROW" >> dumps-fix/card_taps.txt; snap x31_search_row; fi
# ---- changing the language must end the queue that was built for the old choice
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_lang_save --es demo_lang punjabi >/dev/null 2>&1
sleep 6
adb shell dumpsys media_session > dumps-fix/session_after_lang_change.txt 2>&1
snap x13_after_lang_change
# ---- the battery rule: pause, leave the app, wait past the grace period, and prove nothing is left running
adb shell input keyevent 85 >/dev/null 2>&1
sleep 2
adb shell input keyevent 3 >/dev/null 2>&1   # home: the phone is put down, the app is in the background
sleep 70
adb shell dumpsys activity services $P > dumps-fix/services.txt 2>&1
adb shell dumpsys notification --noredact > dumps-fix/notif_idle.txt 2>&1
adb shell pidof $P > dumps-fix/pid.txt 2>&1; echo "(empty above = the process is gone)" >> dumps-fix/pid.txt
adb shell dumpsys power > dumps-fix/power.txt 2>&1
adb shell dumpsys alarm > dumps-fix/alarm.txt 2>&1
adb shell cmd statusbar expand-notifications >/dev/null 2>&1; sleep 4
snap x12_shade_idle
adb shell cmd statusbar collapse >/dev/null 2>&1
# ---- the discriminator: does the track that died on his tablet play here, and two others from the pool?
for Q in "Aeroplane Paal Dabba" "Kesariya Arijit Singh" "Believer Imagine Dragons"; do
  SAFE=$(echo "$Q" | tr ' ' '_')
  adb shell am force-stop $P >/dev/null 2>&1; sleep 3
  adb logcat -c
  adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_play --es demo_q "$Q" >/dev/null 2>&1
  sleep 18
  snap "x40_disc_$SAFE"
  adb shell dumpsys media_session > "dumps-fix/disc_session_$SAFE.txt" 2>&1
  adb logcat -d > "dumps-fix/disc_log_$SAFE.txt" 2>&1
  echo "ran $Q" >> dumps-fix/disc_ran.txt
done
adb logcat -d > dumps-fix/logcat.txt 2>&1
{  echo "== app label"; grep -aE "versionName|application-label|android:label" dumps-fix/pkg.txt | head -3
  echo "== card counts on screen"; cat dumps-fix/card_counts.txt
  echo "== builder escape"; cat dumps-fix/builder_escape.txt
  echo "== home cards"; grep -aE "WavyPool: (shelf row|build done|resolveAll|card |shelf hidden)" dumps-fix/logcat.txt | tail -16
  echo "== playing"; grep -aE "WavyPool: card |ExoPlayerImpl|Playback error|No media id" dumps-fix/logcat.txt | tail -6
  echo "== notification while playing"; grep -aE "pkg=com.wavy.app|android.title=|android.subText=|channel=|NotificationChannel\{mId='music" dumps-fix/notif.txt | head -12
  echo "== notification after idle"; grep -acE "pkg=com.wavy.app" dumps-fix/notif_idle.txt
  echo "== media session label"; grep -aE "package=|metadata|title=" dumps-fix/session.txt | head -8
  echo "== card taps"; cat dumps-fix/card_taps.txt 2>/dev/null
  echo "== card queue lines"; grep -a "WavyCard" dumps-fix/logcat.txt | tail -12
  echo "== picker layout lines"; grep -a "WavyPicker" dumps-fix/logcat.txt | tail -6
  echo "== picker tiles per size"; for f in dumps-fix/picker_tiles_*.txt; do echo "$f: $(cat $f)"; done
  echo "== picker heights per size"; for f in dumps-fix/picker_heights_*.txt; do echo "-- $f"; cat $f; done
  echo "== per-card play logs"; for f in dumps-fix/card_log_*.txt; do echo "-- $f"; cat $f; done
  echo "== language change ends the queue"; grep -a "WavyLang" dumps-fix/logcat.txt | tail -4
  echo "== media session after the change"; grep -aE "state=|description=|metadata" dumps-fix/session_after_lang_change.txt | head -6
  echo "== idle stop"; grep -a "WavyIdle" dumps-fix/logcat.txt | tail -6
  echo "== service after idle"; grep -aE "ServiceRecord|startRequested|isForeground" dumps-fix/services.txt | head -6
  echo "== process after idle"; cat dumps-fix/pid.txt
  echo "== wake locks"; grep -acE "com.wavy.app" dumps-fix/power.txt
  echo "== alarms"; grep -ac "com.wavy.app" dumps-fix/alarm.txt
  echo "== deck audio"; grep -a "WavyAudio" dumps-fix/logcat.txt | tail -4
  echo "== analyser memory"; grep -a "WavyMix" dumps-fix/logcat.txt | tail -2
  echo "== discriminator per track"
  for f in dumps-fix/disc_log_*.txt; do
    echo "-- $f"
    grep -aE "WavyCiPlay|WavyPlay:|WavyUrl|WavyAlt|AltSource|PlaybackException|Playback error" "$f" | tail -14
    sf=${f/disc_log_/disc_session_}
    echo "   session: $(grep -aE 'state=PlaybackState|metadata:' "$sf" | head -4 | tr -s ' ' ' ' | tr '\n' '|')"
  done
  echo "== crashes"; grep -ac "FATAL EXCEPTION" dumps-fix/logcat.txt
  echo "== anr"; grep -ac "ANR in" dumps-fix/logcat.txt
} > dumps-fix/summary.txt
cat dumps-fix/summary.txt
