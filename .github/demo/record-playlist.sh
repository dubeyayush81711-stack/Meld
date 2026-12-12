#!/bin/bash
# Playlist end-to-end on a real signed-in account (not a guest), API 30 low-end.
# Steps: sign in -> create playlist -> open it by the id the app got -> add a song from the song row 3-dot ->
# song shows in the playlist -> force-stop -> reopen -> still there.
# Every step keeps a screenshot AND a uiautomator dump, so a selector that misses can be fixed from the artifacts.
P=com.wavy.app
D=dumps-pl
mkdir -p $D
snap(){ adb exec-out screencap -p > $D/$1.png; }
dump(){ adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml > $D/$1.xml 2>/dev/null; }
tapq(){ c=$(python3 .github/demo/ui.py find "$1") && { adb shell input tap $c; return 0; }; return 1; }
tapt(){ for i in 1 2 3 4 5 6; do c=$(python3 .github/demo/ui.py find "$1") && { adb shell input tap $c; return 0; }; sleep 2; done; echo "NOT FOUND: $1" >> $D/steps.txt; return 1; }
step(){ echo "$(date +%H:%M:%S) $1" >> $D/steps.txt; snap "$1"; dump "$1"; }

: > $D/steps.txt
adb install -r wavy.apk | tail -1
for pm in POST_NOTIFICATIONS RECORD_AUDIO BLUETOOTH_CONNECT NEARBY_WIFI_DEVICES; do adb shell pm grant $P android.permission.$pm 2>/dev/null; done
adb shell settings put global wavy_ci_demo 1
adb shell am force-stop $P; sleep 2
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 14
step 01_home

# --- sign in (real account, not guest): the app's own demo_login deep link ---
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS"
sleep 14
step 02_signed_in
tapt '^Library$'; sleep 6; step 03_library

# --- create a playlist: Library > New playlist icon > "Create playlist" sheet row > name > Create ---
tapt '^New playlist$'; sleep 4; step 05_create_sheet
tapt '^Create playlist$'; sleep 4; step 05b_name_dialog
c=$(python3 .github/demo/ui.py edit 0) && { adb shell input tap $c; sleep 1; adb shell input text "E2El"; sleep 1; adb shell input keyevent 111; }
sleep 1
{ tapt '^Create$' || tapt '^Save$'; } ; sleep 7; step 06_created
tapt '^Library$' >/dev/null 2>&1; sleep 3
tapt '^E2El$'; sleep 6; step 07_playlist_open

# --- add a song: open the player, then its 3-dot sheet (retry: the sheet animates in, a fast tap can miss it) ---
tapt '^Home$'; sleep 6
adb shell input tap 640 900; sleep 8; step 08_player
opened=no
for try in 1 2 3 4; do
  m=$(python3 .github/demo/ui.py findmin 'Song options') && adb shell input tap $m
  sleep 6
  if python3 .github/demo/ui.py find 'Add to playlist' >/dev/null 2>&1; then opened=yes; break; fi
  echo "retry $try: Add to playlist not in the sheet yet" >> $D/steps.txt
done
step 09_song_menu
echo "song_menu_opened=$opened" >> $D/steps.txt
tapt 'Add to playlist'; sleep 6; step 10_add_sheet
tapt '^E2El$'; sleep 8; step 11_added
# a back press can leave the app entirely, so relaunch and open the playlist from the Library
adb shell am force-stop $P; sleep 2
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 14
tapt '^Library$'; sleep 7
tapt '^E2El$'; sleep 8; step 12_playlist_with_song

# --- restart and check it persisted ---
adb shell am force-stop $P; sleep 3
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 14
tapt '^Library$'; sleep 6
tapt '^E2El$'; sleep 7; step 13_after_restart

# --- YouTube playlist import: paste a real public playlist link and let it import ---
tapt '^Library$'; sleep 6
tapt '^New playlist$'; sleep 5; step 20_new_sheet
tapt '^Create playlist$'; sleep 5; step 21_new_dialog
tapt '^Import from YouTube$'; sleep 5; step 22_yt_dialog
adb shell input text 'PLy7lzljZ3FBFQ9he2MrACPbDsdZGmsbeh'; sleep 3; step 23_typed
tapt '^Import$'; sleep 45; step 24_importing
sleep 120; step 25_import_done
{ echo "== dialog after import"
  adb shell uiautomator dump /sdcard/yi.xml >/dev/null 2>&1; adb shell cat /sdcard/yi.xml 2>/dev/null | grep -o 'text="[^"]*"' | head -30
} >> $D/steps.txt

adb logcat -d > $D/logcat.txt 2>/dev/null
grep -a -E "FATAL|ANR in|WavyPerf" $D/logcat.txt > $D/perf.txt 2>/dev/null
echo done
