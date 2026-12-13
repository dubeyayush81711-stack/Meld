#!/bin/bash
# usage: record-tablet.sh (needs DEMO_EMAIL, DEMO_PASS). Runs inside a tablet emulator (pixel_c).
# Signs in, then captures both rotations of Home, Search, Library and the player. Never fails the job.
mkdir -p dumps-tablet
P=com.wavy.app
snap(){ adb exec-out screencap -p > dumps-tablet/$1.png; }
typeslow(){ local s="$1"; adb shell input keyevent 123; for i in $(seq 1 40); do adb shell input keyevent 67; done; for ((i=0;i<${#s};i+=1)); do adb shell input text "${s:i:1}"; sleep 0.25; done; }
tap(){ adb shell input tap $1 $2; }
tapq(){ c=$(python3 .github/demo/ui.py find "$1") && { tap $c; return 0; }; return 1; }
tapt(){ for i in 1 2 3 4 5 6; do c=$(python3 .github/demo/ui.py find "$1") && { tap $c; return 0; }; sleep 2; done; echo "NOT FOUND $1"; return 1; }
rot(){ adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation $1; sleep 5; }
dims(){ adb shell wm size | tail -1 | grep -oE '[0-9]+x[0-9]+'; }
nav(){ local lbl=Home; case $1 in 3) lbl=Search;; 5) lbl=Music;; 7) lbl="Your Library|Library";; esac; tapq "^${lbl}$" || tapt "^${lbl}$"; sleep 4; }
adb install -r wavy.apk | tail -1; adb shell pm grant $P android.permission.POST_NOTIFICATIONS 2>/dev/null; for pm in POST_NOTIFICATIONS BLUETOOTH_CONNECT BLUETOOTH_SCAN NEARBY_WIFI_DEVICES RECORD_AUDIO; do adb shell pm grant $P android.permission.$pm 2>/dev/null; done; adb shell cmd statusbar collapse
adb shell settings put global wavy_ci_demo 1
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 12
snap tab_mode_choice; tapt 'Continue with Enhanced'; sleep 5
snap tab_e0_welcome
tapq '^Get Started$'; for i in 1 2 3 4 5 6 7 8; do adb exec-out screencap -p > dumps/tab_logo_$i.png; done; sleep 2; snap tab_e1_after_getstarted
sleep 2; snap tab_e1b_signin
snap tab_e2_login_form
# sign-in is Google-only in the UI now; the demo uses the app's hidden sign-in door (works only when signed out)
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS"
sleep 16
for try in 1 2 3; do
  if python3 .github/demo/ui.py find 'Continue with Google' >/dev/null 2>&1; then
    adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS"; sleep 14
  else break; fi
done
c=$(python3 .github/demo/ui.py find 'Accept & continue' 2>/dev/null) && { tap $c; sleep 3; adb shell input keyevent 4; sleep 2; }
for k in $(seq 1 12); do
  sleep 3; snap tab_e3_setup$k
  tapq '^(Hindi|Punjabi|English)$'; tapq '^(Hindi|Punjabi|English)$' >/dev/null
  tapq '^(Get started|Let.s go|Start listening|Done|Finish|Continue|Next|Skip|Allow|OK|Create)' || break
done
sleep 8
for i in 1 2 3; do tapq 'Keep on' && break; sleep 2; done; sleep 2
# pixel_c is landscape-native: rotation 1 is its portrait
rot 1; tapq '^Allow$'; sleep 2
# Dismiss the in-app update prompt (older baseline builds).
for i in 1 2 3; do tapq '^Later$' && { sleep 3; break; }; sleep 2; done
snap tab_r1_home
nav 3; snap tab_r1_search
nav 7; snap tab_r1_library
nav 1; sleep 2
tapt 'Play all' || true; sleep 5
d=$(dims); W=${d%x*}; H=${d#*x}
adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb exec-out cat /sdcard/u.xml > dumps-tablet/ui_before_player.xml 2>/dev/null
if c=$(python3 .github/demo/ui.py pill x); then set -- $c; adb shell input swipe ${1} ${2} ${1} ${2} 120; else tap $((W / 2)) $((H - 175)); fi; sleep 4; snap tab_r1_player_a
if c=$(python3 .github/demo/ui.py pill x); then set -- $c; adb shell input tap $(( $1 - 120 )) ${2}; sleep 4; fi; snap tab_r1_player
rot 0; sleep 3; snap tab_r0_player_land
tapq '^Home$' >/dev/null || { adb shell input keyevent 4; sleep 2; }
sleep 2; tapq '^Allow$'; snap tab_r0_home
nav 3; snap tab_r0_search
nav 5; snap tab_r0_music
nav 7; snap tab_r0_library
# dev-383/384: wide party room (two columns) and the two-pane playlist, then the same party room in the narrow rotation
tapq '^Home$' >/dev/null; sleep 2
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route party; sleep 9; snap tab_r0_party
adb shell input keyevent 4; sleep 3
tapq '^Favourites$' >/dev/null && { sleep 6; snap tab_r0_favs; adb shell input keyevent 4; sleep 2; }
# dev-396: artist page two-pane (wide) and single-pane (narrow) evidence
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route "artist::Arijit Singh"; sleep 10; snap tab_r0_artist
adb shell input keyevent 4; sleep 2
rot 1; tapq '^Home$' >/dev/null; sleep 2
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route party; sleep 9; snap tab_r1_party
adb shell input keyevent 4; sleep 2
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route "artist::Arijit Singh"; sleep 10; snap tab_r1_artist
adb shell input keyevent 4; sleep 2
rot 1
# dev-396: foldable inner display (~854dp wide at 2.0 density): rail + two-pane layouts at a foldable width
adb shell wm size 1708x1440; sleep 5
snap tab_fold_home
tapq '^Library$' >/dev/null || tapq '^Your Library$' >/dev/null; sleep 4; snap tab_fold_library
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route "artist::Arijit Singh"; sleep 10; snap tab_fold_artist
adb shell input keyevent 4; sleep 2
adb shell wm size reset
# API 30 playlist check (dev-616): create a playlist from Library, then add the playing song through the
# player 3-dot -> Add to playlist. Screenshots at each step; a crash log dump at the end.
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity >/dev/null 2>&1; sleep 12
snap tab_pl_0_relaunched
tapq '^Library$' >/dev/null || tapq '^Your Library$' >/dev/null; sleep 5
snap tab_pl_1_list
tapq '^Playlists$' >/dev/null; sleep 4; snap tab_pl_1b_chip
tapq '^New playlist$' >/dev/null; sleep 3; snap tab_pl_2_sheet
tapq '^Create playlist$' >/dev/null; sleep 3; snap tab_pl_3_dialog
if c=$(python3 .github/demo/ui.py edit 0); then set -- $c; tap $1 $2; sleep 1; adb shell input text 'API30%sTest'; sleep 2; fi
snap tab_pl_4_typed
tapq '^Create$' >/dev/null; sleep 5; snap tab_pl_5_created
# the two new screens, in both rotations
adb shell input keyevent 4; sleep 2
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route remix; sleep 8; snap tab_remix_land
# ---- the new onboarding steps and the set screen, on the wide layout ----
for r in usecase langpick kindpick nightpick crowdpick set; do
  adb shell am force-stop $P; sleep 2
  adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route $r >/dev/null 2>&1
  sleep 14
  snap tab_onb_$r
done
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route identify; sleep 8; snap tab_identify_land
adb shell input keyevent 4; sleep 2
rot 1
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route remix; sleep 8; snap tab_remix_port
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route identify; sleep 8; snap tab_identify_port
adb shell input keyevent 4; sleep 2
# playlist detail pane on the wide rotation (the iPad-style list + detail)
rot 0; sleep 3
tapq '^Library$' >/dev/null || tapq '^Your Library$' >/dev/null; sleep 5
tapq '^Favourites$' >/dev/null && { sleep 6; snap tab_md_playlist; adb shell input keyevent 4; sleep 2; }
rot 1
# open the player from the mini player pill (Play all opens a party sheet instead), then use its 3-dot
if c=$(python3 .github/demo/ui.py pill x); then set -- $c; tap $1 $2; sleep 6; fi
snap tab_pl_6_player
if c=$(python3 .github/demo/ui.py corner); then set -- $c; tap $1 $2; sleep 4; snap tab_pl_6_menu; else snap tab_pl_6_nocorner; fi
tapq '^Add to playlist$' >/dev/null; sleep 3; snap tab_pl_7_picker
tapq '^API30 Test$' >/dev/null || tapq '^Create new playlist$' >/dev/null; sleep 4; snap tab_pl_8_added
# open the playlist from the list, then kill and relaunch the app and open it again (Ayush, Dec 11)
tapq '^Library$' >/dev/null || tapq '^Your Library$' >/dev/null; sleep 3
tapq '^Playlists$' >/dev/null; sleep 2
tapq '^API30 Test$' >/dev/null; sleep 5; snap tab_pl_10_opened
adb shell am force-stop com.wavy.app; sleep 2
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity >/dev/null 2>&1; sleep 12; snap tab_pl_11_restarted
tapq '^Library$' >/dev/null || tapq '^Your Library$' >/dev/null; sleep 3
tapq '^Playlists$' >/dev/null; sleep 2
tapq '^API30 Test$' >/dev/null; sleep 5; snap tab_pl_12_after_restart
adb shell input keyevent 4; sleep 1; adb shell input keyevent 4; sleep 2; snap tab_pl_9_after
# the gate on a tablet: cover crop on a 4:3 screen
adb shell am force-stop com.wavy.app; sleep 2
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route gate >/dev/null 2>&1
sleep 10; snap tab_gate
# song recognition steps without a microphone: an 8 second tone is pushed to the phone and walked through the
# same path the mic feeds (decode -> PCM -> Chromaprint -> AcoustID), every step logged under WavyFp
python3 -c "
import wave, struct, math
w = wave.open('/tmp/wavy_fp.wav','w'); w.setnchannels(1); w.setsampwidth(2); w.setframerate(44100)
for i in range(44100*8): w.writeframes(struct.pack('<h', int(12000*math.sin(2*math.pi*440*i/44100))))
w.close()"
# the app needs read access to the pushed file: grant it, then hand over the plain /sdcard path
adb shell pm grant com.wavy.app android.permission.READ_EXTERNAL_STORAGE 2>/dev/null
adb push /tmp/wavy_fp.wav /sdcard/wavy_fp.wav >/dev/null 2>&1
adb shell ls -l /sdcard/wavy_fp.wav >> dumps-tablet/fp.txt 2>&1
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route demo_fp --es wavy_fp_file /sdcard/wavy_fp.wav >/dev/null 2>&1
sleep 15
adb logcat -d | grep -a "WavyFp" > dumps-tablet/fp.txt 2>/dev/null
adb logcat -d > dumps-tablet/logcat.txt 2>/dev/null; adb logcat -d -b crash > dumps-tablet/crash.txt 2>/dev/null
exit 0
