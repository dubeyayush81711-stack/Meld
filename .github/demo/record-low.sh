#!/bin/bash
# Low-end reproduction: 2 cores, 2 GB RAM, Android 11 (API 30) - the same class as Ayush's tablet.
# Opens the app, walks Home -> a section -> back, and captures what a freeze leaves behind.
mkdir -p dumps-low
P=com.wavy.app
SWX=$(adb shell wm size | grep -o "[0-9]*x[0-9]*" | head -1 | cut -dx -f1); SWX=$((SWX/2)); echo "screen width half=$SWX" >> /dev/null
snap(){ adb exec-out screencap -p > dumps-low/$1.png; }
tapq(){ c=$(python3 .github/demo/ui.py find "$1") && { adb shell input tap $c; return 0; }; return 1; }
tapt(){ for i in 1 2 3 4 5 6; do c=$(python3 .github/demo/ui.py find "$1") && { adb shell input tap $c; return 0; }; sleep 2; done; echo "NOT FOUND $1"; return 1; }
gfxwin(){ local name="$1"; shift; adb shell dumpsys gfxinfo $P reset >/dev/null 2>&1; "$@" >/dev/null 2>&1; sleep 4; { echo "== $name"; adb shell dumpsys gfxinfo $P | grep -E "Total frames rendered|Janky frames|50th percentile|90th percentile|95th percentile"; } >> dumps-low/gfx_windows.txt; }
adb install -r wavy.apk | tail -1
adb shell pm grant $P android.permission.POST_NOTIFICATIONS 2>/dev/null
for pm in POST_NOTIFICATIONS RECORD_AUDIO BLUETOOTH_CONNECT NEARBY_WIFI_DEVICES; do adb shell pm grant $P android.permission.$pm 2>/dev/null; done
adb shell settings put global wavy_ci_demo 1
adb shell cmd statusbar collapse
# Measurements must be of the app, not the welcome screen: finish onboarding and sign in first (Ayush, Dec 11).
sleep 10

# tap INSIDE a page (not the tab bar) and say whether the screen actually reacted
tapdiff(){ b=$(adb shell uiautomator dump /sdcard/d1.xml >/dev/null 2>&1; adb shell cat /sdcard/d1.xml 2>/dev/null | md5sum | cut -c1-8)
  adb shell input tap $1 $2; sleep 4
  a=$(adb shell uiautomator dump /sdcard/d2.xml >/dev/null 2>&1; adb shell cat /sdcard/d2.xml 2>/dev/null | md5sum | cut -c1-8)
  if [ "$b" = "$a" ]; then echo "inpage_tap_$3=no_change"; else echo "inpage_tap_$3=changed"; fi; }

tapt '^Get Started$' >/dev/null 2>&1
sleep 8
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS"
sleep 18
snap low_0_signed_in
if python3 .github/demo/ui.py find '^Search$' >/dev/null 2>&1; then echo "gate=in_app" > dumps-low/gate.txt; else echo "gate=stuck_on_welcome" > dumps-low/gate.txt; fi
# cold start: am start -W reports the launch timings on the device clock (host clock skew made the old number negative)
adb shell am force-stop $P; sleep 2
adb shell am start -W -n com.wavy.app/com.metrolist.music.wavy.WavyActivity 2>/dev/null | tr -d '\r' | grep -E "TotalTime|WaitTime|Status" > dumps-low/timings.txt
sleep 12
snap low_1_home
# home -> a section -> back, three times: this is the path Ayush says freezes
for round in 1 2 3; do
  tapt '^Search$' >/dev/null 2>&1; sleep 6; snap low_2_search_$round
  tapq '^Home$' >/dev/null 2>&1; sleep 8; snap low_3_home_back_$round
  # frame stats per action, not wall clock around fixed sleeps: reset gfxinfo, do one action, read the window
  gfxwin "open_section_$round" adb shell input tap 640 900
  snap low_4_section_$round
  gfxwin "back_$round" adb shell input keyevent 4
  snap low_5_back_$round
done
# frame stats for the last few seconds of scrolling and tapping
adb shell dumpsys gfxinfo $P framestats > dumps-low/gfxinfo.txt 2>/dev/null
adb shell dumpsys gfxinfo $P > dumps-low/gfxinfo_summary.txt 2>/dev/null
adb shell dumpsys activity processes | grep -A3 "$P" > dumps-low/proc.txt 2>/dev/null
adb logcat -d > dumps-low/logcat.txt 2>/dev/null
adb logcat -d -b crash > dumps-low/crash.txt 2>/dev/null
grep -a -E "StrictMode|Skipped [0-9]+ frames|ANR in|FATAL" dumps-low/logcat.txt > dumps-low/perf.txt 2>/dev/null
adb root >/dev/null 2>&1; sleep 2
adb shell ls -la /data/anr > dumps-low/anr_list.txt 2>/dev/null
adb shell "cat /data/anr/traces.txt 2>/dev/null | tail -400" > dumps-low/anr_traces.txt 2>/dev/null
adb shell "cat /data/anr/anr_* 2>/dev/null | tail -400" >> dumps-low/anr_traces.txt 2>/dev/null
# ---- quality presets: same phone, same screen, same three swipes, three profiles ----
: > dumps-low/quality.txt
for t in 0 1 2; do
  adb shell settings put global wavy_tier $t
  adb shell am force-stop $P; sleep 2
  adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 16
  adb shell dumpsys gfxinfo $P reset >/dev/null 2>&1
  for k in 1 2 3; do adb shell input swipe 640 1200 640 700 300; sleep 1; done
  sleep 3
  { echo "== tier $t"; adb logcat -d | grep -a "WavyPerf" | tail -1
    adb shell dumpsys gfxinfo $P | grep -E "Total frames rendered|Janky frames|50th percentile|90th percentile"
  } >> dumps-low/quality.txt
done
adb shell settings delete global wavy_tier

# ---- song recognition, end to end, without a microphone: a real public-domain recording goes through the app's
#      own decode -> chromaprint -> AcoustID path (route demo_fp) and every step is logged ----
: > dumps-low/fp.txt
curl -sL "https://jzamdwqmvvywxcjwodwy.supabase.co/storage/v1/object/public/app/fp_test8.wav" -o /tmp/fp_test.wav 2>/dev/null
if [ -s /tmp/fp_test.wav ]; then
  adb push /tmp/fp_test.wav /sdcard/wavy_fp.wav >/dev/null 2>&1
  adb logcat -c
  adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route demo_fp --es wavy_fp_file /sdcard/wavy_fp.wav >/dev/null 2>&1
  sleep 25
  adb logcat -d | grep -a "WavyFp" >> dumps-low/fp.txt
  snap fp_result
fi

# ---- language: pick Hindi through Settings, then Home must be Hindi ----
: > dumps-low/lang.txt
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route settings >/dev/null 2>&1; sleep 5
tapt '^Content and display$' >/dev/null 2>&1; sleep 4
tapt '^Languages for music$' >/dev/null 2>&1; sleep 4; snap lang_0_settings
tapt '^Hindi$' >/dev/null 2>&1; sleep 2
tapt '^Save languages$' >/dev/null 2>&1; sleep 8; snap lang_1_saved
adb shell input keyevent 4; sleep 2; adb shell input keyevent 4; sleep 2
tapq '^Home$' >/dev/null 2>&1; sleep 12; snap lang_2_home
{ echo "== language settings screens kept as screenshots"; } >> dumps-low/lang.txt

# ---- what the cache and the memory actually cost on this profile ----
{ echo "== cache on disk (KB)"
  adb root >/dev/null 2>&1; sleep 1
  adb shell du -sk /data/data/$P/cache 2>/dev/null; adb shell du -sk /data/data/$P/cache/coil 2>/dev/null
  echo "== memory (PSS, KB)"
  adb shell dumpsys meminfo $P 2>/dev/null | grep -E "TOTAL PSS|Java Heap|Native Heap" | head -4
  echo "== profile line from logcat"
  adb logcat -d | grep -a "WavyPerf" | tail -2
} > dumps-low/cost.txt 2>&1

# ---- input liveness: taps that should switch tabs, counted ----
: > dumps-low/input.txt
if ! adb shell dumpsys activity activities | grep -q "mResumedActivity.*com.wavy.app"; then adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 10; fi
resp=0; tries=0
for i in 1 2 3 4 5 6; do
  tapt '^Search$' >/dev/null 2>&1; sleep 3; snap inp_a
  tapt '^Home$' >/dev/null 2>&1; sleep 3; snap inp_b
  tries=$((tries+1))
  [ "$(md5sum dumps-low/inp_a.png | cut -d' ' -f1)" != "$(md5sum dumps-low/inp_b.png | cut -d' ' -f1)" ] && resp=$((resp+1))
done
{ echo "input_pairs=$tries responded=$resp"
  tapdiff 640 600 home_card | tee -a dumps-low/input.txt
  tapdiff 640 750 home_row2 | tee -a dumps-low/input.txt
    adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route settings >/dev/null 2>&1; sleep 4
  tapt '^Diagnostics$' >/dev/null 2>&1; sleep 3
  adb shell uiautomator dump /sdcard/dg.xml >/dev/null 2>&1
  echo "== diagnostics page text"
  adb shell cat /sdcard/dg.xml 2>/dev/null | grep -o 'text="[^"]*"' | head -20
adb logcat -d | grep -a -E "Input dispatching timed out|Application is not responding|Skipped [0-9]+ frames" | tail -8
} >> dumps-low/input.txt

# ---- idle: no touch for two and a half minutes; a quiet app draws almost nothing ----
: > dumps-low/idle.txt
if ! adb shell dumpsys activity activities | grep -q "mResumedActivity.*com.wavy.app"; then adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 10; fi
adb shell dumpsys gfxinfo $P reset >/dev/null 2>&1
sleep 150
{ echo "== idle frames (2.5 min, no touch)"; adb shell dumpsys gfxinfo $P | grep -E "Total frames rendered|Janky frames|50th percentile|90th percentile"; } >> dumps-low/idle.txt
adb logcat -d | grep -a -E "ANR in|FATAL" | tail -5 >> dumps-low/idle.txt
adb shell "ls /data/anr/ 2>/dev/null | wc -l" >> dumps-low/idle.txt

# ---- onboarding: every step of the new flow, photographed on the low phone ----
: > dumps-low/onboarding.txt
for r in usecase langpick kindpick nightpick crowdpick; do
  adb shell am force-stop $P; sleep 2
  adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route $r >/dev/null 2>&1
  sleep 14
  snap onb_$r
  { echo "== $r"; adb logcat -d | grep -aE "WavyLang|WavyHook" | tail -3; } >> dumps-low/onboarding.txt
done
# the language step's selected state: tap the first card, then the wedding pill
adb shell am force-stop $P; sleep 2
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route langpick >/dev/null 2>&1
sleep 12; adb shell input tap 320 700; sleep 2; snap onb_langpick_selected

# ---- identify: a real recording goes through the whole recognition path and must come back as a track on screen ----
: > dumps-low/identify.txt
if [ -s /tmp/fp_test.wav ]; then
  # the clip has to be somewhere a release build can read: /sdcard needs a storage permission on API 30 and the
  # app's own Android/data folder is not writable over adb, so the emulator is rooted and the clip is left in a
  # world-readable /data/local/tmp
  adb root >/dev/null 2>&1; adb wait-for-device
  adb shell chmod 755 /data/local/tmp >/dev/null 2>&1
  adb push /tmp/fp_test.wav /data/local/tmp/wavy_id.wav >/dev/null 2>&1
  adb shell chmod 644 /data/local/tmp/wavy_id.wav >/dev/null 2>&1
  IDD=/data/local/tmp
  echo "clip at $IDD/wavy_id.wav: $(adb shell ls -l $IDD/wavy_id.wav 2>&1 | tr -d '\r')" >&2
  adb shell am force-stop $P; sleep 2
  adb logcat -c
  # the recognition service throttles a burst of calls, so the clip gets two tries a minute apart
  for n in 1 2; do
    adb shell am force-stop $P; sleep 2
    adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route demo_identify --es wavy_id_file $IDD/wavy_id.wav >/dev/null 2>&1
    sleep 60
    if [ $n = 1 ]; then snap identify_result; else snap identify_result_$n; fi
    if ! adb logcat -d | grep -aq "ci result=none"; then echo "identify: hit on try $n" > /tmp/id_hit; break; fi
    echo "identify: try $n was a miss" >&2
  done
  { echo "== which provider served it, and what came back"
    adb logcat -d | grep -aE "WavyFind|WavyNet|WavyGw" | tail -20
  } >> dumps-low/identify.txt
fi

# ---- the party set: open it, let it build, press the big button, and read the deck handover from the log ----
: > dumps-low/set.txt
adb shell am force-stop $P; sleep 2
adb logcat -c
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route set >/dev/null 2>&1
sleep 100; snap set_list
# the approve button publishes its own centre, so the tap lands on the real control instead of a guessed spot
W=$(adb shell wm size | grep -o "[0-9]*x[0-9]*" | head -1 | cut -dx -f1)
H=$(adb shell wm size | grep -o "[0-9]*x[0-9]*" | head -1 | cut -dx -f2)
XY=$(adb logcat -d | grep -a "approve center=" | tail -1 | sed 's/.*approve center=//')
if [ -z "$XY" ]; then XY="$((W/2)),$((H-200))"; fi
X=${XY%,*}; Y=${XY#*,}
if [ "$X" -ge "$W" ]; then X=$((W-40)); fi
if [ "$Y" -ge "$H" ]; then Y=$((H-40)); fi
echo "tap approve at $X $Y (reported ${XY:-none}, screen ${W}x${H})" >> dumps-low/set.txt
adb shell input tap $X $Y; sleep 30; snap set_player_1
sleep 90; snap set_player_2
sleep 90; snap set_player_3
{ echo "== every deck line"
  adb logcat -d | grep -aE "WavySet|WavyHook" | tail -60
} >> dumps-low/set.txt

# ---- the gate: the opening screen, and a frame of it opening ----
: > dumps-low/gate.txt
adb shell am force-stop $P; sleep 2
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route gate >/dev/null 2>&1
sleep 10; snap gate_1
GW=$(adb shell wm size | grep -o "[0-9]*x[0-9]*" | head -1 | cut -dx -f1)
GH=$(adb shell wm size | grep -o "[0-9]*x[0-9]*" | head -1 | cut -dx -f2)
adb shell input tap $((GW/2)) $((GH/3))
sleep 0.2; snap gate_opening
sleep 4; snap gate_after

# ---- the cut, timed on a silent file: the same clock, the same fade, no network needed ----
: > dumps-low/deck.txt
adb shell am force-stop $P; sleep 2
adb logcat -c
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route demo_deck >/dev/null 2>&1
sleep 22; snap deck_1
sleep 12; snap deck_2
sleep 14; snap deck_3
{ echo "== deck proof: silent file, real clock, real fade"
  adb logcat -d | grep -aE "WavySet" | tail -40
} >> dumps-low/deck.txt

# ---- remix: seed two real songs, open the editor, tap Export exactly where the button reports itself, read the file ----
: > dumps-low/remix.txt
adb shell am force-stop $P; sleep 2
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route demo_remix >/dev/null 2>&1
sleep 45; snap remix_seeded
adb logcat -d | grep -a "WavyRemix" > dumps-low/remix.txt
XY=$(grep -a "export center=" dumps-low/remix.txt | tail -1 | sed 's/.*export center=//')
if [ -n "$XY" ]; then
  W=$(adb shell wm size | grep -o "[0-9]*x[0-9]*" | head -1 | cut -dx -f1)
  H=$(adb shell wm size | grep -o "[0-9]*x[0-9]*" | head -1 | cut -dx -f2)
  X=${XY%,*}; Y=${XY#*,}
  if [ "$X" -ge "$W" ]; then X=$((W-40)); fi
  if [ "$Y" -ge "$H" ]; then Y=$((H-40)); fi
  echo "tap $X $Y (reported $XY, screen ${W}x${H})" >> dumps-low/remix.txt
  adb shell input tap $X $Y
  for n in 1 2 3 4 5 6; do
    sleep 30
    if adb logcat -d | grep -aq "WavyRemix: saved "; then break; fi
  done
  snap remix_exported
fi
{ echo "== the app's own log lines: seeding, then the saved file"
  adb logcat -d | grep -a "WavyRemix" | tail -10
  echo "== share sheet"
  adb shell dumpsys activity activities | grep -a -m2 -E "ResolverActivity|mResumedActivity"
  echo "== rendered files on disk"
  adb shell ls -l /sdcard/Android/data/$P/cache 2>/dev/null | tail -6
} >> dumps-low/remix.txt

# ---- mini player: one tap must open the full player, and it must draw promptly ----
: > dumps-low/mini.txt
# make sure something is playing and the app is in front, so the mini player exists
in_app(){ adb shell dumpsys activity activities | grep -q "mResumedActivity.*com.wavy.app"; }
if ! in_app; then adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 10; fi
adb shell input tap 640 900; sleep 6
# close the player with its own chevron, not a back press: back can leave the app entirely
adb shell input tap 312 168; sleep 4
if ! in_app; then adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 10; adb shell input tap 640 900; sleep 6; adb shell input tap 312 168; sleep 4; fi
echo "in_app_before_mini=$(in_app && echo yes || echo no)" >> dumps-low/mini.txt
mp=$(python3 .github/demo/ui.py pill 2>/dev/null)
# fallback: the mini player sits just above the system nav bar, centred
if [ -z "$mp" ]; then mp="$SWX 1640"; fi
if [ -n "$mp" ]; then
  adb shell dumpsys gfxinfo $P reset >/dev/null 2>&1
  # no uiautomator polling in the measured window: each dump takes ~2s and inflated the old open_ms
  adb shell input tap $mp
  sleep 3
  snap mini_player_open
  adb shell dumpsys gfxinfo $P framestats > dumps-low/mini_frames.txt 2>/dev/null
  if python3 .github/demo/ui.py find '^Queue$' >/dev/null 2>&1 || python3 .github/demo/ui.py find '^Lyrics$' >/dev/null 2>&1; then opened=yes; fi
  { echo "mini_tap_at=$mp opened=$opened"
    adb shell dumpsys gfxinfo $P | grep -E "Total frames rendered|Janky frames|50th percentile|90th percentile"; } >> dumps-low/mini.txt
else echo "mini_pill=not_found" >> dumps-low/mini.txt; fi

# ---- scroll probe: does each list actually move? (Ayush: "scroll hi nahi ho raha") ----
# A swipe that moves the list changes the pixels; a swipe the app swallows leaves the screen identical.
scrolltest(){
  local name="$1"
  # the measurement is only valid with the app in front: the launcher also changes pixels on a swipe
  if ! adb shell dumpsys activity activities | grep -q "mResumedActivity.*com.wavy.app"; then
    adb shell monkey -p com.wavy.app -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 10
  fi
  local fg="no"
  adb shell dumpsys activity activities | grep -q "mResumedActivity.*com.wavy.app" && fg="yes"
  # the screen must be the one we mean: a swipe on the wrong page measures nothing
  local marker="${2:-}"
  local onscreen="n/a"
  if [ -n "$marker" ]; then onscreen="no"; python3 .github/demo/ui.py find "$marker" >/dev/null 2>&1 && onscreen="yes"; fi
  snap "scroll_${name}_a"
  # three swipes, settle between each: a software-rendered emulator drops frames, so one swipe is not enough evidence
  adb shell input swipe $SWX 1400 $SWX 500 400; sleep 3
  snap "scroll_${name}_b"
  adb shell input swipe $SWX 1400 $SWX 500 400; sleep 3
  snap "scroll_${name}_c"
  local a b c
  a=$(md5sum dumps-low/scroll_${name}_a.png | cut -d' ' -f1)
  b=$(md5sum dumps-low/scroll_${name}_b.png | cut -d' ' -f1)
  c=$(md5sum dumps-low/scroll_${name}_c.png | cut -d' ' -f1)
  local moved="no"
  [ "$a" != "$b" ] && moved="yes"
  [ "$a" != "$c" ] && moved="yes"
  echo "scroll_$name foreground=$fg screen_ok=$onscreen moved_after_swipe=$moved (a=$a b=$b c=$c)" >> dumps-low/scroll.txt
  # frames the list actually drew while scrolling: reset, three flings, read (a static screen renders nothing)
  adb shell dumpsys gfxinfo $P reset >/dev/null 2>&1
  for k in 1 2 3; do adb shell input swipe 540 1400 540 600 120; sleep 1; done
  sleep 2
  { echo "== scroll_frames_$name"; adb shell dumpsys gfxinfo $P | grep -E "Total frames rendered|Janky frames|50th percentile|90th percentile|95th percentile|99th percentile"; } >> dumps-low/gfx_windows.txt
}
: > dumps-low/scroll.txt
scrolltest home '^Search$'
tapt '^Search$' >/dev/null 2>&1; sleep 6; scrolltest search 'Trending'
tapq '^Home$' >/dev/null 2>&1; sleep 6
tapt '^Library$' >/dev/null 2>&1; sleep 7; scrolltest library 'Playlists'
# Settings has no label in the nav rail; the app's own widget route opens it deterministically
adb shell am start -n com.wavy.app/com.metrolist.music.wavy.WavyActivity --es wavy_widget_route settings >/dev/null 2>&1; sleep 7
# the node tree: is there a scrollable node on the page at all, and where are its bounds?
adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > dumps-low/settings_tree.xml 2>/dev/null
grep -o 'scrollable="[a-z]*"' dumps-low/settings_tree.xml | sort | uniq -c > dumps-low/settings_scrollable.txt 2>/dev/null
grep -o 'bounds="[^"]*"[^>]*scrollable="true"' dumps-low/settings_tree.xml >> dumps-low/settings_scrollable.txt 2>/dev/null
scrolltest settings 'Playback'
# where do drags die? three start points on the same page: low (mini player zone), middle, and a slow short drag
dragprobe(){ local tag="$1"; shift; snap "dp_${tag}_a"; "$@" >/dev/null 2>&1; sleep 2; snap "dp_${tag}_b"
  [ "$(md5sum dumps-low/dp_${tag}_a.png | cut -d' ' -f1)" != "$(md5sum dumps-low/dp_${tag}_b.png | cut -d' ' -f1)" ] && echo "settings_drag_$tag=moved" >> dumps-low/scroll.txt || echo "settings_drag_$tag=no_move" >> dumps-low/scroll.txt; }
dragprobe from_low    adb shell input swipe $SWX 1400 $SWX 500 300
dragprobe from_mid    adb shell input swipe $SWX 900 $SWX 400 300
dragprobe slow_short  adb shell input swipe $SWX 800 $SWX 600 800
# a SPage page (Column + verticalScroll) against a LazyColumn page (a playlist), to see which kind fails
tapt '^Playback$' >/dev/null 2>&1; sleep 6
scrolltest playback 'SponsorBlock'
adb shell input keyevent 4; sleep 3
adb shell input keyevent 4; sleep 3
tapt '^Library$' >/dev/null 2>&1; sleep 6
tapt 'Favourites' >/dev/null 2>&1; sleep 7
scrolltest playlist_page 'Favourites'
adb logcat -d | grep -a -E "Skipped [0-9]+ frames|Davey" | tail -30 > dumps-low/jank.txt 2>/dev/null
exit 0
