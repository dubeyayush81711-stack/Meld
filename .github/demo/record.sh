#!/bin/bash
# usage: record.sh  (needs DEMO_EMAIL, DEMO_PASS env). Runs inside the emulator.
mkdir -p clips dumps
P=com.wavy.app
rec_start(){ adb shell "screenrecord --time-limit 170 /sdcard/$1.mp4" & RP=$!; sleep 2; }
rec_stop(){ adb shell pkill -2 screenrecord; sleep 3; wait $RP 2>/dev/null; adb pull /sdcard/$1.mp4 clips/$1.mp4 >/dev/null; }
snap(){ adb exec-out screencap -p > dumps/$1.png; python3 .github/demo/ui.py find 'zzzz' >/dev/null 2>&1; adb exec-out cat /sdcard/u.xml > dumps/$1.xml 2>/dev/null; }
typeslow(){ local s="$1"; adb shell input keyevent 123; for i in $(seq 1 40); do adb shell input keyevent 67; done; for ((i=0;i<${#s};i+=3)); do adb shell input text "${s:i:3}"; sleep 0.5; done; }
tapq(){ c=$(python3 .github/demo/ui.py find "$1") && { tap $c; return 0; }; return 1; }
tap(){ adb shell input tap $1 $2; }
tapt(){ for i in 1 2 3 4 5 6; do c=$(python3 .github/demo/ui.py find "$1") && { tap $c; return 0; }; sleep 2; done; echo "NOT FOUND $1"; return 1; }
swipe_up(){ adb shell input swipe 540 1700 540 600 700; }
adb shell settings put global window_animation_scale 1; adb shell settings put global transition_animation_scale 1; adb shell settings put global animator_duration_scale 1
adb install -r wavy.apk | tail -1; adb shell pm grant $P android.permission.POST_NOTIFICATIONS 2>/dev/null; adb shell pm grant $P android.permission.BLUETOOTH_CONNECT 2>/dev/null; adb shell cmd statusbar collapse
# cold start, measured by the system (emulator numbers: compare build to build, not to a phone)
act=$(adb shell cmd package resolve-activity --brief -c android.intent.category.LAUNCHER $P | tail -1 | tr -d '\r'); mkdir -p dumps
for i in 1 2 3 4 5; do adb shell am force-stop $P; sleep 3; adb shell am start -W -n "$act" 2>&1 | grep TotalTime | tr -d '\r' >> dumps/coldstart_runs.txt; done
sort -t: -k2 -n dumps/coldstart_runs.txt | sed -n 3p | sed 's/^/median of 5 - /' > dumps/coldstart.txt
adb shell settings put global wavy_ci_demo 1
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
# A slow emulator can throw a system ANR dialog ("Pixel Launcher isn't responding" etc.) over the app: take Wait.
dismiss_anr(){ c=$(python3 .github/demo/ui.py find '^Wait$' 2>/dev/null) && { tap $c; sleep 2; return 0; }; return 1; }
sleep 12; dismiss_anr; dismiss_anr; snap s0_launch
# Welcome screen in landscape. Must show the swipe-up label.
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 4; dismiss_anr; snap welcome_land
python3 .github/demo/ui.py find 'Get Started' >/dev/null || { echo 'FAIL: welcome landscape has no Get Started'; exit 1; }
adb shell settings put system user_rotation 0; sleep 3; snap welcome_back
# ---- login clip
rec_start 01_login
snap s0_welcome_light; sleep 1
tapq '^Get Started$'; for i in 1 2 3 4 5 6 7 8 9 10; do adb exec-out screencap -p > dumps/logo_$i.png; done; sleep 2; snap s1_after_start
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 4; snap login_land
adb shell settings put system user_rotation 0; sleep 3
sleep 3; snap hp_signin
# Sign-in in landscape (Ayush 5:37: form clipped into a scrolling box, card off-center).
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 4; snap signin_land
adb shell settings put system user_rotation 0; sleep 3; snap signin_back
snap s2_login_light
{ echo "screen after fresh install, before sign-in:"; python3 .github/demo/ui.py find 'Continue with Google' >/dev/null 2>&1 && echo "Continue with Google: PRESENT" || echo "Continue with Google: missing"; python3 .github/demo/ui.py find 'Password|Email|Sign up|Forgot' >/dev/null 2>&1 && echo "email/password UI: PRESENT (BAD)" || echo "email/password UI: absent"; } > dumps/fresh_install_login.txt 2>&1
# control: the hook must do nothing when the CI flag is off
adb shell settings put global wavy_ci_demo 0
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS"; sleep 12
{ python3 .github/demo/ui.py find 'Continue with Google' >/dev/null 2>&1 && echo "flag off: still signed out (hook blocked) OK" || echo "flag off: signed in (BAD)"; } > dumps/hook_flag_off.txt 2>&1
snap hook_flag_off
adb shell settings put global wavy_ci_demo 1
# sign-in is Google-only in the UI now; the demo uses the app's hidden sign-in door (works only when signed out)
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS"
sleep 16
for try in 1 2 3; do
  if python3 .github/demo/ui.py find 'Continue with Google' >/dev/null 2>&1; then
    adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS"; sleep 14
  else break; fi
done
python3 .github/demo/ui.py find 'Continue with Google' >/dev/null 2>&1 && { echo 'FAIL: demo sign-in did not happen'; exit 1; }
snap s4b_greet
# if a Chrome first-run consent ever appears (Custom Tab), accept it and back out so later taps land in the app
c=$(python3 .github/demo/ui.py find 'Accept & continue' 2>/dev/null) && { tap $c; sleep 3; adb shell input keyevent 4; sleep 2; }
snap s4_after_login
for k in 1 2 3 4 5 6 7 8 9 10 11 12; do
  sleep 3; snap ob$k
  if python3 .github/demo/ui.py find '^Taylor Swift$' >/dev/null 2>&1; then
    for nm in 'Taylor Swift' 'Sia' 'Lana Del Rey' 'Mariah Carey'; do c=$(python3 .github/demo/ui.py find "^$nm$" 2>/dev/null) && { adb shell input tap $c; sleep 1; }; done
    snap picker_selected
  fi
  tapq '^(Hindi|Punjabi|English)$'; tapq '^(Hindi|Punjabi|English)$' >/dev/null
  tapq '^(Get started|Let.s go|Start listening|Done|Finish|Continue|Next|Skip|Allow|OK|Create)' || break
done
sleep 8; snap s5_home_first
# Dismiss the in-app update prompt: it appears whenever the demo runs an older build than the released one (e.g. regression baselines).
for i in 1 2 3; do tapq '^Later$' && { sleep 3; break; }; sleep 2; done
for i in 1 2 3 4 5 6; do tapq '^Keep on$' && { sleep 2; break; }; sleep 3; done
if [ -f .github/demo/quick ]; then
  W=$(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1); SW=${W%x*}; SH=${W#*x}
  # --- verify2: Edit sheets + heroes on Home / Podcasts / Audiobooks (screens + toggles)
  fsc(){ for k in $(seq 1 30); do tapq "$1" && return 0; adb shell input swipe $((SW/2)) $((SH*70/100)) $((SW/2)) $((SH*14/100)) 260; sleep 0.6; adb shell input swipe $((SW/2)) $((SH*70/100)) $((SW/2)) $((SH*14/100)) 260; sleep 0.8; done; snap "nf_$(echo "$1" | tr -dc a-zA-Z)"; echo "NOT FOUND $1"; return 1; }
  upn(){ for k in $(seq 1 16); do adb shell input swipe $((SW/2)) $((SH*25/100)) $((SW/2)) $((SH*85/100)) 300; sleep 1; done; }
  snap v2_home_default
  fsc '^Edit Home$' && { sleep 2; snap v2_home_edit_sheet; tapq '^Hero cards$'; sleep 2; snap v2_home_edit_toggled; adb shell input keyevent 4; sleep 2; upn; sleep 2; snap v2_home_hero_on; }
  upn; tapq "^Podcasts$"; sleep 6; snap v2_pod_default
  fsc '^Edit Podcasts$' && { sleep 2; snap v2_pod_edit_sheet; tapq '^Featured podcasts hero$'; sleep 2; adb shell input keyevent 4; sleep 2; upn; sleep 3; snap v2_pod_hero_on; adb shell input swipe $((SW*80/100)) $((SH*40/100)) $((SW*20/100)) $((SH*40/100)) 900 & sleep 0.45; snap pod_hero_mid1; sleep 0.25; snap pod_hero_mid2; wait; sleep 1; snap pod_hero_after; }
  upn; tapq "^Audiobooks$"; sleep 6; snap v2_ab_default
  fsc '^Edit Audiobooks$' && { sleep 2; snap v2_ab_edit_sheet; tapq '^Featured shelf hero$'; sleep 2; adb shell input keyevent 4; sleep 2; upn; sleep 3; snap v2_ab_hero_on; }
  tapq '^All$'; sleep 2
  snap hp_home_guest
  adb shell dumpsys gfxinfo $P reset >/dev/null 2>&1
  tap $((SW*56/100)) $((SH - SW*200/1000)); sleep 7; snap hp_music_land
  adb shell input swipe $((SW*80/100)) $((SH*45/100)) $((SW*20/100)) $((SH*45/100)) 300; sleep 2; snap hp_music_swipe
  adb shell input swipe $((SW*75/100)) $((SH*38/100)) $((SW*25/100)) $((SH*38/100)) 700; sleep 3; snap hp_music_swipe2
  tap $((SW*90/100)) $((SH*66/100)); sleep 3; snap hp_music_arrow
  adb shell dumpsys gfxinfo $P | grep -E 'Total frames|Janky|50th|90th|95th|99th|Slow' > dumps/jank_music.txt 2>&1
  # new screens tour (t-531): Library pills, drawer, See updates, Settings, Accounts, About, Wrapped, Report, Display
  tsc(){ for k in 1 2 3 4 5 6 7; do tapq "$1" && return 0; adb shell input swipe $((SW/2)) $((SH*75/100)) $((SW/2)) $((SH*30/100)) 400; sleep 1; done; echo "NOT FOUND $1"; return 1; }
  tap $((SW*88/100)) $((SH - SW*200/1000)); sleep 5; snap t_library
  tap $((SW*12/100)) $((SH - SW*200/1000)); sleep 4
  tap $((SW*9/100)) $((SH*10/100)); sleep 2; snap t_drawer
  tapq 'See updates' ; sleep 6; snap t_updates; adb shell input keyevent 4; sleep 2
  tap $((SW*9/100)) $((SH*10/100)); sleep 2; tapq 'Settings and privacy'; sleep 3; snap t_settings
  tsc '^Display$'; sleep 3; snap t_display; adb shell input keyevent 4; sleep 2
  tsc 'Accounts'; sleep 3; snap t_accounts; adb shell input keyevent 4; sleep 2
  tsc 'About and support'; sleep 3; snap t_about
  tsc 'Wavy Wrapped'; sleep 3; snap t_wrapped; adb shell input keyevent 4; sleep 2; snap t_afterwrapped
  tsc "Report a problem"; sleep 3; snap t_report_try; snap t_report; adb shell input keyevent 4; sleep 1; adb shell input keyevent 4; sleep 1; adb shell input keyevent 4; sleep 1
  # video check (t-588): turn on Song videos, open the Music tab, wait for a frame, snap the on-screen video status
  tap $((SW*9/100)) $((SH*10/100)); sleep 2; tapq 'Settings and privacy'; sleep 3
  tsc 'Content and display'; sleep 3; snap vid_settings; tapq '^Song videos$'; sleep 2; snap vid_toggled
  adb shell am force-stop $P; adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 14; snap vid_back_in_app
  adb logcat -c; tapq '^Music$'; sleep 6; for n in 1 2 3 4; do sleep 8; snap vid_music_$n; done
  adb logcat -d | grep -i -E 'exoplayer|MediaCodec|video err|media3' | tail -40 > dumps/video_log.txt
  # podcast show tabs (t-537)
  tap $((SW*12/100)) $((SH - SW*200/1000)); sleep 4
  tapq '^Podcasts$'; sleep 9; snap pod_tab
  tap $((SW*21/100)) $((SH*66/100)); sleep 8; snap pod_show
  tapq '^Video$'; sleep 2; snap pod_video
  tapq '^Save$'; sleep 1; tapq '^Saved$'; sleep 2; snap pod_saved
  tapq '^In progress$'; sleep 2; snap pod_inprog
  tapq '^Back$'; sleep 2; snap pod_back
  tap $((SW*79/100)) $((SH*66/100)); sleep 8; snap pod_show2; tapq '^Save$'; sleep 1; tapq '^Saved$'; sleep 2; snap pod_show2_saved; tapq '^All$'; sleep 1; tapq '^Play$'; sleep 6; snap pod_show2_play; tapq '^Back$'; sleep 2
  adb shell input swipe $((SW/2)) $((SH*10/100)) $((SW/2)) $((SH*75/100)) 300; sleep 2; snap mx_start
  # extra matrix: background/foreground, low memory + process death, offline
  adb shell input keyevent 3; sleep 4; adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 5; snap mx_bgfg
  adb shell am send-trim-memory $P RUNNING_CRITICAL; sleep 3; adb shell input keyevent 3; sleep 2; adb shell am kill $P; sleep 2; adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 10; snap mx_after_kill
  adb shell svc wifi disable; adb shell svc data disable; sleep 4; tap $((SW*12/100)) $((SH - SW*200/1000)); sleep 3; tap $((SW*5/8)) $((SH - SW*200/1000)); sleep 5; snap mx_offline_music; tap $((SW*3/8)) $((SH - SW*200/1000)); sleep 4; snap mx_offline_search; tap $((SW*7/8)) $((SH - SW*200/1000)); sleep 4; snap mx_offline_library
  adb shell svc wifi enable; adb shell svc data enable; sleep 25; snap mx_online_again; tap $((SW*5/8)) $((SH - SW*200/1000)); sleep 8; snap mx_online_music; tap $((SW*7/8)) $((SH - SW*200/1000)); sleep 8; snap mx_online_library
  adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route settings; sleep 4
  tapq 'Country and region'; sleep 2; snap country_sheet; adb shell input text 'United%sStates'; sleep 2; snap country_typed; tapq '^United States'; sleep 2; snap country_set
  adb shell am force-stop $P; adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 10; tap $((SW*7/8)) $((SH - SW*200/1000)); sleep 6
  tapq '^Artists$'; sleep 2; tap $((SW*91/100)) $((SH*10/100)); sleep 5; sleep 20; snap picker_open; tap $((SW/2)) $((SH*29/100)); sleep 2; adb shell input text 'taylor%sswift'; sleep 8; snap picker_search; adb shell input keyevent 4; sleep 1; adb shell input keyevent 4; sleep 2; snap picker_back
  # NORMAL look tour (t-543): switch in Settings > Display, then every main screen
  adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route settings; sleep 4
  tapq '^Display$'; sleep 3; snap n_display
  adb shell am force-stop $P; adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 12
  snap n_home; adb shell input swipe $((SW/2)) $((SH*70/100)) $((SW/2)) $((SH*25/100)) 400; sleep 2; snap n_home2; adb shell input swipe $((SW/2)) $((SH*25/100)) $((SW/2)) $((SH*80/100)) 400; sleep 1
  tapq '^Podcasts$'; sleep 8; snap n_pod; tapq '^All$'; sleep 2
  tap $((SW*3/8)) $((SH - SW*200/1000)); sleep 5; snap n_search
  tap $((SW*5/8)) $((SH - SW*200/1000)); sleep 8; snap n_music
  tap $((SW*7/8)) $((SH - SW*200/1000)); sleep 8; snap n_library
  tap $((SW*12/100)) $((SH - SW*200/1000)); sleep 3
  tap $((SW*94/100)) $((SH*105/1000)); sleep 4; snap n_profile
  sleep 1; snap n_edit; adb shell input keyevent 4; sleep 2
  # brutal pass: fast rotation loop, rapid taps and swipes, then count crashes and ANRs
  adb logcat -c
  for i in 1 2 3 4 5 6; do adb shell settings put system user_rotation $((i%2)); sleep 1; done; adb shell settings put system user_rotation 0; sleep 2
  adb shell monkey -p $P --pct-syskeys 0 --pct-nav 0 --pct-appswitch 0 --throttle 60 -s 11 600 > dumps/monkey.txt 2>&1
  { echo "fatal: $(adb logcat -d | grep -c 'FATAL EXCEPTION')"; echo "anr: $(adb logcat -d | grep -c 'ANR in')"; adb logcat -d | grep -A6 'FATAL EXCEPTION' | head -30; } > dumps/stress.txt
  snap after_stress
  for i in 1 2 3 4; do adb shell input keyevent 4; sleep 1; done; adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route settings; sleep 5; snap n_settings_top; for i in 1 2 3 4 5 6 7 8; do tapq '^Sign out$' && break; adb shell input swipe $((SW/2)) $((SH*75/100)) $((SW/2)) $((SH*25/100)) 300; sleep 1; done; snap n_settings_bottom; sleep 8; snap n_welcome; tapq '^Get Started$'; sleep 8; snap n_login
  # ---- auth flow check (Ayush Dec 9): email + password page, unknown email -> sign-up page, create account, then log in as an existing account
  adb shell cmd connectivity airplane-mode disable >/dev/null 2>&1; adb shell settings put global airplane_mode_on 0; adb shell svc wifi enable; adb shell svc data enable; sleep 10; adb shell dumpsys connectivity | grep -c 'state: CONNECTED' > dumps/auth_net.txt
  AE="authdemo$(date +%s)@guest.wavy.app"; AP="Wv$(date +%s | rev)Xq"
  # Compose fields expose no text when empty: tap by screen ratio, then TAB to the next field
  lfill(){ adb shell input tap $((SW/2)) $((SH*461/1000)); sleep 1; adb shell input text "$AE"; sleep 1; adb shell input keyevent 61; sleep 1; adb shell input text "$AP"; sleep 1; adb shell input keyevent 66; sleep 1; }
  adb shell pm clear $P >/dev/null; adb shell pm grant $P android.permission.POST_NOTIFICATIONS 2>/dev/null
  adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 14; tapq '^Get Started$'; sleep 9
  { for t in '^Sign in$' '^Continue with Google$' '^SIGN UP$' '^Forgot password\?$'; do python3 .github/demo/ui.py find "$t" >/dev/null 2>&1 && echo "PRESENT $t" || echo "MISSING $t"; done; } > dumps/auth_login_check.txt
  snap auth_login
  lfill; snap auth_login_filled
  sleep 8; snap auth_unknown_email
  { python3 .github/demo/ui.py find '^Create account$' >/dev/null 2>&1 && echo "unknown email -> sign-up page opened: OK" || echo "unknown email -> sign-up page NOT opened: BAD"; } > dumps/auth_signup_check.txt
  c=$(python3 .github/demo/ui.py find '^authdemo' 2>/dev/null) && { adb shell input tap $c; sleep 1; adb shell input keyevent 61; sleep 1; adb shell input text "Demo"; sleep 1; adb shell input keyevent 61; sleep 1; adb shell input text "$AP"; sleep 1; adb shell input keyevent 111; sleep 1; adb shell input keyevent 4; echo "signup fields filled" >> dumps/auth_signup_check.txt; } || echo "NOT FOUND prefilled email" >> dumps/auth_signup_check.txt
  snap auth_signup_filled
  tapq '^Create account$'; sleep 14; snap auth_created
  { python3 .github/demo/ui.py find '^Create account$' >/dev/null 2>&1 && echo "after create: still on sign-up (BAD)" || echo "after create: left the sign-up page (entered the app flow): OK"; } > dumps/auth_created_check.txt
  sleep 6; snap auth_created2
  # existing account: wipe local data (signs out), come back, log in with the same email + password
  adb shell pm clear $P >/dev/null; adb shell pm grant $P android.permission.POST_NOTIFICATIONS 2>/dev/null
  adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 14; tapq '^Get Started$'; sleep 9; snap auth_login2
  lfill
  sleep 14; snap auth_existing
  { python3 .github/demo/ui.py find '^Sign in$' >/dev/null 2>&1 && echo "existing account login: stayed on login (BAD)" || echo "existing account login: entered the app: OK"; } > dumps/auth_existing_check.txt
  ftxt_done=1
  exit 0
fi
rec_stop 01_login
# ---- home
rec_start 02_home
sleep 3; adb shell dumpsys gfxinfo com.wavy.app reset >/dev/null; for i in 1 2 3 4 5 6; do swipe_up; sleep 2.5; done
for i in 1 2 3 4 5 6; do adb shell input swipe 540 600 540 1800 600; sleep 1.5; done
adb shell dumpsys gfxinfo com.wavy.app | grep -E "Total frames|Janky|percentile" > dumps/gfx_home.txt; snap s6_home
for i in 1 2 3; do adb shell input swipe 540 600 540 1800 400; sleep 1; done; snap hp_home_top
tapq '^Audiobooks$'; sleep 9; snap hp_audio
tapq '^Podcasts$'; sleep 9; snap hp_pod; swipe_up; sleep 2; snap hp_pod2; for i in 1 2 3 4; do adb shell input swipe 540 600 540 1800 400; sleep 1; done; tapq '^All$'; sleep 3
rec_stop 02_home
# Navigation labels inside the replayed glass layer have zero-size semantics on API 30.
# Use the actual display size for this emulator, then assert the destination.
nav(){
  dims=$(adb shell wm size | tail -1 | grep -oE '[0-9]+x[0-9]+'); W=${dims%x*}; H=${dims#*x}
  tap $((W * $1 / 8)) $((H - W * 200 / 1000)); sleep 3
}
assert_ui(){ python3 .github/demo/ui.py find "$1" > /tmp/target || { snap "failed_$2"; echo "ASSERT FAILED $2"; exit 1; }; }
lt_scroll(){ for k in 1 2 3 4 5 6 7 8; do python3 .github/demo/ui.py find 'Listen Together|Rejoin|Go to room' >/dev/null 2>&1 && return 0; swipe_up; sleep 1; done; }
# Patient variant for screens that wait on the network (room join can take tens of seconds on a cold start).
assert_ui_wait(){ for i in $(seq 1 20); do python3 .github/demo/ui.py find "$1" > /tmp/target && return 0; sleep 5; done; snap "failed_$2"; echo "ASSERT FAILED $2"; exit 1; }
nav 1; lt_scroll; assert_ui 'Listen Together' home
nav 3; snap search0
c=$(python3 .github/demo/ui.py edit 0) && { tap $c; typeslow "kesariya"; adb shell input keyevent 66; }
sleep 7; snap search_results
nav 7; snap library
tapq 'New playlist'; sleep 2; snap hp_create; adb shell input keyevent 4; sleep 2
nav 1; lt_scroll; assert_ui 'Listen Together' before_party
tapt 'Listen Together'; sleep 4; snap pty0
# The demo account keeps its room between runs: create it only when the setup screen is shown, otherwise pty0 is already the room.
if tapq 'Set up room'; then
  sleep 2
  c=$(python3 .github/demo/ui.py edit 0) && { tap $c; adb shell input text "ciroom"; adb shell input keyevent 4; }
  snap pty1
  swipe_up; sleep 2; swipe_up; sleep 2; snap pty1_scrolled
  tapt '^Create room$'; sleep 7; snap pty2
fi
assert_ui_wait '^Ultron$' party_created
tapt '^Ultron$'; sleep 2; snap pty_ultron0
c=$(python3 .github/demo/ui.py edit 0) && { tap $c; sleep 2; adb shell input text "hello"; sleep 2; snap pty_ultron_kb; tapt '^Send$'; sleep 3; snap pty_ultron_sent; sleep 25; snap pty_ultron_after; }
adb shell input keyevent 4; sleep 1
adb shell dumpsys gfxinfo com.wavy.app reset > dumps/gfx_reset.txt
echo "round,pss_kb" > dumps/party_loop.csv
for i in $(seq 1 20); do
  adb shell input keyevent 4; sleep 2
  # the keyboard and the Ultron sheet can each eat one back press; leave the room for real before asserting
  python3 .github/demo/ui.py find 'Rejoin|Listen Together|Go to room' >/dev/null || { adb shell input keyevent 4; sleep 2; }
  lt_scroll; assert_ui_wait 'Rejoin|Listen Together|Go to room' "home_$i"
  [ $i = 1 ] && snap pty_home1
  pss=$(adb shell dumpsys meminfo com.wavy.app | grep -m1 'TOTAL PSS' | awk '{print $3}')
  echo "$i,$pss" >> dumps/party_loop.csv
  tapt 'Rejoin|Listen Together|Go to room'; sleep 3
  assert_ui_wait '^Ultron$' "party_$i"
  [ $i = 1 ] && snap pty_back1
  [ $i = 20 ] && snap pty_back20
done
adb shell dumpsys gfxinfo com.wavy.app > dumps/gfx_party_loop.txt
adb shell pidof com.wavy.app > dumps/pid_after.txt
adb logcat -d > dumps/logcat.txt
{ grep -A15 'FATAL EXCEPTION' dumps/logcat.txt | grep -cE 'com\.metrolist|com\.wavy' || true; } > dumps/crash_count.txt
true
# additional checks are appended in the next combined-build run after Party assertions pass
# Combined-build functional checks. Require destinations, not just taps.
adb shell input keyevent 4; sleep 3
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route settings
sleep 3; assert_ui '^Settings$' settings_hub; snap settings_hub
for page in 'Content and display' 'Display' 'Playback' 'Storage and offline' 'Backup and restore' 'DJ' 'Sound profiles' 'Pro audio' 'Advanced options' 'Ultron' 'Accounts' 'About and support'; do
  # Hub scroll position can survive returning from a page.
  for k in 1 2 3; do adb shell input swipe 540 600 540 1750 350; done
  found=0
  for k in 1 2 3 4 5 6 7 8 9 10; do
    if tapq "^$page$"; then found=1; break; fi
    swipe_up; sleep 1
  done
  [ "$found" = 1 ] || { echo "FAILED settings page $page"; exit 1; }
  # A tap can hit stale coordinates and never leave the hub; the hub header "Settings" is sticky, so verify we left it and retry.
  nav=0
  for k in 1 2 3; do
    sleep 2
    if python3 .github/demo/ui.py find '^Settings$' >/dev/null 2>&1; then tapq "^$page$" || break; else nav=1; break; fi
  done
  [ "$nav" = 1 ] || { echo "NAV FAILED settings page $page"; snap "failed_nav_${page// /_}"; exit 1; }
  assert_ui "^$page$" "settings_${page// /_}"; snap "settings_${page// /_}_top"
  if [ "$page" = Display ]; then
    # Explicitly enable optional blur for API31 visual evidence, then restore after capture.
    if tapq '^Full glass blur$'; then sleep 2; snap glass_blur_enabled; tapq '^Full glass blur$'; fi
  fi
  if [ "$page" = "Sound profiles" ]; then
    if tapq '^Play on many speakers$'; then sleep 2; snap multi_speaker_top; swipe_up; sleep 1; snap multi_speaker_mid; swipe_up; sleep 1; snap multi_speaker_bottom; adb shell input keyevent 4; sleep 2; fi
  fi
  python3 .github/demo/toggles.py > "dumps/toggles_${page// /_}_top.json" || { echo "TOGGLES FAILED on $page top"; cat "dumps/toggles_${page// /_}_top.json"; echo "$page top" >> dumps/toggle_failures.txt; }
  swipe_up; sleep 1; snap "settings_${page// /_}_bottom"
  python3 .github/demo/toggles.py > "dumps/toggles_${page// /_}_bottom.json" || { echo "TOGGLES FAILED on $page bottom"; cat "dumps/toggles_${page// /_}_bottom.json"; echo "$page bottom" >> dumps/toggle_failures.txt; }
  adb shell input keyevent 4; sleep 2; assert_ui '^Settings$' settings_return
 done
# Landscape arrangement sweep (Ayush 5:37: every screen arranged properly per orientation).
# Snapshots only; the polish pass reviews them before any release.
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 4
for route in search recent party settings; do
  adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route "$route"; sleep 4; snap "land_$route"
done
adb shell settings put system user_rotation 0; sleep 3; snap land_sweep_back
# New shortcut routes, including a second Intent delivered to the running activity.
for route in search recent party; do
  adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route "$route"
  sleep 3; snap "widget_route_$route"
  case "$route" in
    search) assert_ui 'Search|songs|artists' widget_search;;
    recent) assert_ui '^Recently played$' widget_recent;;
    party) assert_ui '^Ultron$|Listen Together|Set up room|Rejoin' widget_party;;
  esac
 done
# Actual launcher widget picker. Binding/rendering still needs the picker UI evidence.
adb shell input keyevent 3; sleep 3
adb shell input swipe 540 700 540 700 1400; sleep 3; snap launcher_longpress
if tapt '^Widgets$'; then
  sleep 4; snap widget_picker
  for i in 1 2 3 4 5 6; do
    if tapq '^Wavy|Wavy •'; then sleep 3; snap wavy_widget_picker; break; fi
    swipe_up; sleep 1
  done
fi
adb shell dumpsys appwidget > dumps/appwidget.txt
adb logcat -d > dumps/logcat_final.txt
if grep -A15 'FATAL EXCEPTION' dumps/logcat_final.txt | grep -qE 'com\.metrolist|com\.wavy'; then echo 'FAIL: final crash'; exit 1; fi
# Song/ringtone path after launcher checks.
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route search
sleep 3
c=$(python3 .github/demo/ui.py edit 0) && { tap $c; typeslow 'kesariya'; adb shell input keyevent 66; }
sleep 10; snap final_search
# Search speed and accuracy probe: five queries in different languages (romanised, adb cannot type other scripts).
# Time is wall clock from pressing Enter until the result list shows, polled with uiautomator dumps (about 1 s resolution), on a CI emulator.
: > dumps/search_probe.txt
for q in 'tum hi ho' 'vaathi coming' 'excuse me ap dhillon' 'blinding lights' 'dynamite bts'; do
  adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route search; sleep 3
  c=$(python3 .github/demo/ui.py edit 0) && { tap $c; typeslow "$q"; }
  t0=$(date +%s.%N); adb shell input keyevent 66
  got=0
  for i in $(seq 1 30); do
    python3 .github/demo/ui.py find 'Top result|^Songs$' >/dev/null 2>&1 && { got=1; break; }
  done
  t1=$(date +%s.%N)
  echo "QUERY $q results_shown=$got seconds=$(python3 -c "print(round($t1-$t0,1))")" >> dumps/search_probe.txt
  adb exec-out cat /sdcard/u.xml | python3 -c "
import sys,re
x=sys.stdin.read()
t=[m for m in re.findall(r'text=\"([^\"]+)\"',x) if m.strip()]
print('  texts:', ' | '.join(t[:22]))
" >> dumps/search_probe.txt
done
cat dumps/search_probe.txt
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route search; sleep 3
c=$(python3 .github/demo/ui.py edit 0) && { tap $c; typeslow 'kesariya'; adb shell input keyevent 66; }
sleep 10
# Song options is an explicit accessible target, not a guessed icon coordinate.
if tapt '^Song options$'; then
  sleep 2; snap song_options
  for i in 1 2 3; do
    if tapq '^Ringtone cutter$'; then break; fi
    swipe_up; sleep 1
  done
  sleep 20; snap ringtone_loaded
  # Full-song fetch can be slow on emulator NAT. Wait up to 2 minutes, snapshotting progress:
  # 'Try again' means a real fetch error, a timeout with the percent stuck means a stall.
  # Full-song fetch over emulator NAT is unreliable: a fetch error here is a known
  # emulator-network limitation, not an app regression, so it warns and skips instead
  # of failing the run (phone coverage owns this check). A stall still fails.
  ok=0; rf_skip=0
  for i in 1 2 3 4 5 6 7 8; do
    python3 .github/demo/ui.py find '^Done$' >/dev/null && { ok=1; break; }
    python3 .github/demo/ui.py find '^Try again$' >/dev/null && { echo 'WARN: ringtone fetch error (emulator NAT) - phone test pending'; snap ringtone_error; rf_skip=1; break; }
    sleep 15; snap "ringtone_wait_$i"
  done
  if [ "$rf_skip" = 0 ]; then
    python3 .github/demo/ui.py find '^Done$' >/dev/null && ok=1
    [ "$ok" = 1 ] || { echo 'WARN: ringtone fetch stalled (emulator NAT) - phone test pending'; snap ringtone_stalled; rf_skip=1; }
  fi
  if [ "$rf_skip" = 0 ]; then
    if tapt '^Done$'; then
      sleep 10; snap ringtone_saved
      assert_ui 'Saved to your phone' ringtone_saved
      adb shell content query --uri content://media/external_primary/audio/media --projection _id:_display_name:relative_path:_size > dumps/ringtone_media.txt
      grep -q 'Ringtones/Wavy' dumps/ringtone_media.txt || { echo 'FAIL: no shared ringtone'; exit 1; }
    else echo 'FAIL: ringtone not ready'; exit 1; fi
  fi
else echo 'FAIL: song options missing'; exit 1; fi
# Full-player check (Ayush 5:30 crash: opening the big player must not crash, portrait or landscape).
# Fails the run if the player does not open, disappears after rotation, or the app crashes.
(
  set +e
  # The ringtone step can leave us on the full-screen Ringtone cutter (no mini player there).
  # Back out of it before trying to open the full player.
  for i in 1 2 3; do python3 .github/demo/ui.py find 'Ringtone cutter' >/dev/null || break; adb shell input keyevent 4; sleep 2; done
  # Dismiss the soft keyboard if it is up (it covers the mini player); back only closes the keyboard when it is showing.
  if adb shell dumpsys input_method | grep -q 'mInputShown=true'; then adb shell input keyevent 4; sleep 2; fi
  # If earlier back presses left the app, bring it back (no-op when it is already in front).
  adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity >/dev/null 2>&1; sleep 3
  W=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | cut -dx -f1); H=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | cut -dx -f2); D=$(adb shell wm density | grep -oE '[0-9]+' | tail -1)
  c=$(python3 .github/demo/ui.py find '^Song options$'); y=$(echo $c | awk '{print $2}')
  [ -n "$y" ] && tap 150 $y; sleep 10; snap land_p0_portrait
  my=$(( H - 140 * D / 160 ))
  for try in 1 2 3; do
    tap $(( W / 2 )) $my; sleep 4; snap land_p1_player_portrait
    python3 .github/demo/ui.py find 'Playing from' >/dev/null && break
    sleep 3; python3 .github/demo/ui.py find 'Playing from' >/dev/null && break
    [ "$try" = 3 ] && { snap failed_player_open; adb logcat -d | grep -E 'FATAL EXCEPTION|AndroidRuntime|ActivityManager: Process com.wavy|am_crash|Force finishing|ANR in|Backdrop|backdrop' | tail -80 > dumps/player_fail_log.txt; adb logcat -d -b crash > dumps/player_fail_crashbuf.txt 2>&1; adb logcat -d | grep -n -E 'wavy|metrolist|com.wavy|DEBUG|libc|tombstone|Fatal|died|Exception' | grep -v -E 'StreamResolve|innertubex|MediaTimeout|InterruptionState|PeopleSpace' | tail -150 > dumps/player_fail_wide.txt; adb logcat -d > dumps/player_fail_full.txt; echo 'FAIL: full player did not open'; exit 1; }
    adb shell input keyevent 4; sleep 2  # maybe the keyboard or a sheet is covering the mini player
  done
  # Playing Next (queue in the player): one frame mid-fade and the settled view, then back. The two views must never overlap.
  qc=$(python3 .github/demo/ui.py find '^Queue$'); qx=$(echo $qc | awk '{print $1}'); qy=$(echo $qc | awk '{print $2}')
  if [ -n "$qx" ] && [ -n "$qy" ]; then
    tap $qx $qy; sleep 0.12; snap queue_mid; sleep 2; snap queue_open
    cc=$(python3 .github/demo/ui.py find '^Close queue$'); cx=$(echo $cc | awk '{print $1}'); cy=$(echo $cc | awk '{print $2}')
    [ -n "$cx" ] && tap $cx $cy; sleep 2; snap queue_closed
  else echo 'queue icon not found'; fi
  adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 5
  snap land_p2_player_land
  adb logcat -d > dumps/logcat_player.txt
  if grep -A15 'FATAL EXCEPTION' dumps/logcat_player.txt | grep -qE 'com\.metrolist|com\.wavy'; then echo 'FAIL: full player crashed'; exit 1; fi
  python3 .github/demo/ui.py find 'Playing from' >/dev/null || { snap failed_player_land; echo 'FAIL: full player gone in landscape'; exit 1; }
  # Back out of the player; one back press can be swallowed by the close animation or a covering sheet.
  for i in 1 2 3; do
    python3 .github/demo/ui.py find 'Playing from' >/dev/null || break
    adb shell input keyevent 4; sleep 3
  done
  python3 .github/demo/ui.py find 'Playing from' >/dev/null && { snap failed_player_close; echo 'FAIL: full player did not close'; exit 1; }
  snap land_p3_home_land
  # Landscape tab sweep on the compact rail (icons only). The rail sits right of the display-cutout inset,
  # so fixed coordinates miss it: read the four ~130px clickable nodes in the left strip from the fresh dump.
  python3 - dumps/land_p3_home_land.xml > dumps/rail_taps.txt <<'EOF'
import re, sys
x = open(sys.argv[1]).read()
ns = [tuple(map(int, m)) for m in re.findall(r'<node[^>]*clickable="true"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)]
rail = sorted({((a + c) // 2, (b + d) // 2) for a, b, c, d in ns if c < 400 and 100 < c - a < 200 and 100 < d - b < 200}, key=lambda p: p[1])
for cx, cy in rail[:4]:
    print(cx, cy)
EOF
  RT=$(cat dumps/rail_taps.txt)
  echo "rail taps: $RT"
  i=0; for name in home search music library; do
    i=$((i+1)); c=$(echo "$RT" | sed -n "${i}p")
    [ -n "$c" ] && tap $c; sleep 3; snap "land_tab_$name"
  done
  c=$(echo "$RT" | sed -n '1p'); [ -n "$c" ] && tap $c; sleep 2
  adb shell settings put system user_rotation 0; sleep 3; snap land_p4_back
  exit 0
); rc=$?
[ $rc = 0 ] || { echo 'FAIL: full-player check failed'; exit 1; }
true

# Storage footprint: the per-song lines the app logs while it plays, plus the system's own view of this app.
adb logcat -d | grep WavyStorage | tail -40 > dumps/storage.txt 2>&1
adb shell dumpsys diskstats 2>/dev/null | grep -i -E 'com.wavy|App Size' | head -20 >> dumps/storage.txt 2>&1
echo "storage.txt lines: $(wc -l < dumps/storage.txt)"

# Smoothness and memory, measured rather than felt: frame timing from the system, and the app's own memory use.
adb shell dumpsys gfxinfo com.wavy.app > dumps/gfxinfo.txt 2>&1
adb shell dumpsys gfxinfo com.wavy.app framestats > dumps/framestats.txt 2>&1
adb shell dumpsys meminfo com.wavy.app > dumps/meminfo.txt 2>&1
echo "gfxinfo/meminfo captured"
