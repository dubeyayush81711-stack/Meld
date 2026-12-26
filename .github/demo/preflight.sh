#!/bin/bash
# Pre-flight: photograph the fixed screen list at all four reference sizes, then assert on the pictures.
# A failing pre-flight means no APK goes out, so this runs before the build is handed over, not after.
set -u
D=dumps-preflight
mkdir -p "$D"
P=com.wavy.app
SIZES="588x1280 1280x588 800x1280 1280x800"
snap(){ adb exec-out screencap -p > "$D/$1.png"; }
dumpx(){ adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > "$D/$1.xml" 2>/dev/null; }
# the navigation bar's own position, not the status bar's: the two are both mSurfacePosition lines
# every line the dump prints for the nav bar: the last one can be a (0,0) placeholder, so the checker reads
# all of them and keeps the ones in the bottom third of the screen
bars(){ adb shell dumpsys window 2>/dev/null | grep -a 'ITYPE_NAVIGATION_BAR' > "$D/$1.bar"; }
route(){ adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route "$@" >/dev/null 2>&1; }
# A failed dump leaves the previous screen's tree in place, and tapping a label found in that stale tree lands on
# whatever now sits at those coordinates: that is how the song-menu step tapped a row and started playback instead
# of opening the sheet (16 Dec). Delete both copies first, and retry when the label is not in the fresh tree.
tapOn(){ local i xy; for i in 1 2 3; do rm -f /tmp/u.xml; adb shell rm -f /sdcard/u.xml >/dev/null 2>&1; adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > /tmp/u.xml 2>/dev/null; xy=$(python3 .github/demo/tap.py "$1" 2>/dev/null); if [ -n "$xy" ]; then adb shell input tap $xy; sleep 3; return 0; fi; sleep 3; done; echo "tapOn: '$1' not on screen" >> "$D/wrongscreen.txt"; return 1; }
# the app can land on the welcome screen when the demo sign-in did not take: retry it instead of photographing a login page
ensureLogin(){
  local a
  for a in 1 2 3; do
    adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > /tmp/cur.xml 2>/dev/null
    if ! grep -q 'Get Started' /tmp/cur.xml 2>/dev/null; then return 0; fi
    tapOn "Get Started"; sleep 5
    route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS"; sleep 20
  done
  return 1
}
# a screenshot of the wrong screen is worse than no screenshot: say which marker was missing
expectNotWelcome(){ if grep -q 'Get Started' "$D/$1.xml" 2>/dev/null; then echo "$1: wrong screen, welcome page" >> "$D/wrongscreen.txt"; fi; }
expect(){ if ! grep -q "$1" "$D/$2.xml" 2>/dev/null; then echo "$2: wrong screen, no '$1'" >> "$D/wrongscreen.txt"; fi; }
# A capture must not be taken while the screen still says it is loading. The 12:51 gates failed four captures at 588x1280
# with "Loading podcasts...", "Getting your songs ready..." and "counting...", which is the emulator being slow rather
# than a broken layout, and a false red is as bad as a false green. Wait for the loading text to clear, then capture
# anyway, so a screen that is genuinely stuck still fails and still says which text it was stuck on.
# scroll a long settings page until a marker appears: the marker decides, not a fixed number of swipes
# scroll a long settings page until a marker appears, then one more short swipe so the marked row is fully on screen.
# the swipe follows the screen it is running on: the first version used fixed y values and failed on both landscape sizes (18 Dec).
scrollTo(){ local i u; for i in 1 2 3 4 5 6 7 8; do adb shell uiautomator dump /sdcard/s.xml >/dev/null 2>&1; u=$(adb shell cat /sdcard/s.xml 2>/dev/null); case "$u" in *"$1"*) adb shell input swipe $((SW/2)) $((SH*5/8)) $((SW/2)) $((SH/2)) 250 >/dev/null 2>&1; sleep 2; return 0 ;; esac; adb shell input swipe $((SW/2)) $((SH*5/8)) $((SW/2)) $((SH/4)) 300 >/dev/null 2>&1; sleep 2; done
  # Overshooting is as bad as not reaching: the row can pass between two dumps (20 Dec, heart target at 588x1280 was
  # already above the fold when the loop gave up). Come back up in small steps before giving up.
  for i in 1 2 3 4; do adb shell input swipe $((SW/2)) $((SH/2)) $((SW/2)) $((SH*7/10)) 400 >/dev/null 2>&1; sleep 1; adb shell uiautomator dump /sdcard/s.xml >/dev/null 2>&1; u=$(adb shell cat /sdcard/s.xml 2>/dev/null); case "$u" in *"$1"*) return 0 ;; esac; done; return 0; }
waitLoaded(){ local i u; for i in $(seq 1 10); do adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1; u=$(adb shell cat /sdcard/w.xml 2>/dev/null); case "$u" in *"Loading podcasts"*|*"Getting your songs ready"*|*"counting"*|*"Building the set"*|*"Picking the songs"*) sleep 4 ;; *) return 0 ;; esac; done; return 0; }
# drag the open sheet's list towards its end, at whatever size the emulator is running
# wm size prints two lines once an override is set ("Physical size: 2560x1800" and "Override size: 588x1280").
# Reading the whole output made H "1280 2560x1800", and a bad number inside $(( )) does not just fail the swipe:
# it aborted the script, so every size after the first was never photographed (16 Dec). Take the last WxH only.
scrollSheet(){ local sz W H; sz=$(adb shell wm size 2>/dev/null | grep -o '[0-9][0-9]*x[0-9][0-9]*' | tail -1); [ -n "$sz" ] || return 0; W=${sz%x*}; H=${sz#*x}; adb shell input swipe $((W/2)) $((H*7/8)) $((W/2)) $((H/2)) 500; }
# A 300 ms swipe from three quarters down flung a short sheet away instead of scrolling it, and the end-state
# capture then showed home (17 Dec, songmenu_end at 1280x800). Slower and from lower down fixes the fling; if the
# sheet still goes, open it again so the end state is the sheet rather than whatever was behind it.
sheetBack(){ rm -f /tmp/u.xml; adb shell rm -f /sdcard/u.xml >/dev/null 2>&1; adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > /tmp/u.xml 2>/dev/null; grep -q 'wavy-song-sheet' /tmp/u.xml && return 0; route demo_sheet --es wavy_sheet songmenu; sleep 5; }
# A track row is what the song-menu step taps, and on a wide screen the rows sit below the tiles: scroll the page up
# before looking for one, or the step fails with "not on screen" on every landscape size (16 Dec).
scrollPage(){ local sz W H; sz=$(adb shell wm size 2>/dev/null | grep -o '[0-9][0-9]*x[0-9][0-9]*' | tail -1); [ -n "$sz" ] || return 0; W=${sz%x*}; H=${sz#*x}; adb shell input swipe $((W/2)) $((H*3/4)) $((W/2)) $((H/4)) 260; sleep 1; adb shell input swipe $((W/2)) $((H*3/4)) $((W/2)) $((H/4)) 260; sleep 2; }
# Find a row that sits below a sheet's fold: scroll the sheet and look again, up to N times, then tap it.
tapScroll(){ local label n i xy; label=$1; n=${2:-3}; for i in $(seq 1 $n); do rm -f /tmp/u.xml; adb shell rm -f /sdcard/u.xml >/dev/null 2>&1; adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > /tmp/u.xml 2>/dev/null; xy=$(python3 .github/demo/tap.py "$label" 2>/dev/null); if [ -n "$xy" ]; then adb shell input tap $xy; sleep 3; return 0; fi; scrollSheet; sleep 2; done; echo "tapScroll: '$label' not on screen" >> "$D/wrongscreen.txt"; return 1; }
dismiss(){ adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > /tmp/u.xml 2>/dev/null; local xy; xy=$(python3 .github/demo/tap.py "Later" 2>/dev/null); [ -n "$xy" ] && adb shell input tap $xy && sleep 2; }

adb wait-for-device
for i in $(seq 1 80); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break; sleep 3; done
sleep 8
adb install -r wavy.apk | tail -1
for pm in POST_NOTIFICATIONS BLUETOOTH_CONNECT RECORD_AUDIO; do adb shell pm grant $P android.permission.$pm 2>/dev/null; done
adb shell settings put global wavy_ci_demo 1
adb shell settings put global wavy_ci_card 1
adb shell cmd statusbar collapse

# sign in once, the way settings-shots.sh does it: the demo_login route on the first launch of the activity, before
# anything else touches the app. Without this every capture is the welcome screen.
adb logcat -c
adb shell am force-stop $P >/dev/null 2>&1; sleep 2
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS" >/dev/null 2>&1
sleep 30
ensureLogin || echo "preflight: still signed out after three attempts"
adb logcat -d 2>/dev/null | grep -aiE "WavyAuth|WavyLogin|demo_login|signIn|invalid|password" | tail -40 > "$D/login.txt"

for SZ in $SIZES; do
  adb shell wm size "$SZ" >/dev/null 2>&1; adb shell wm density reset >/dev/null 2>&1; sleep 4; SW=${SZ%x*}; SH=${SZ#*x}
  for SCREEN in home library search podcasts songpage songmenu songmenu_end playeroptions equalizer langsheet queue miniplayer player playerc playerm playertitle playerlong lyricsA lyricsB settings wizard1 wizard2 wizard3 wizard4 wizard5 card stats settings_playback; do
    adb shell am force-stop $P >/dev/null 2>&1; sleep 2
    adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 8
    case $SCREEN in
      home)     route main; sleep 8; dismiss ;;
      library)  route main; sleep 8; dismiss; route demo_page --ei wavy_tab 3; sleep 8 ;;
      search)   route main; sleep 8; dismiss; route demo_page --ei wavy_tab 1; sleep 6 ;;
      podcasts) route main; sleep 8; dismiss; route demo_page --es wavy_cat "Podcasts"; sleep 8 ;;
      songpage) route main; sleep 8; dismiss; route demo_page --ei wavy_tab 2; sleep 8 ;;
      songmenu) route demo_sheet --es wavy_sheet songmenu; sleep 8 ;;
      songmenu_end) route demo_sheet --es wavy_sheet songmenu; sleep 6; scrollSheet; sleep 2; sheetBack ;;
      playeroptions) route main; sleep 8; dismiss; route demo_load --es demo_q "Ashke"; sleep 10; route demo_page --ez wavy_full true; sleep 10; tapOn "Player options"; sleep 4 ;;
      queue)    route main; sleep 8; dismiss; route demo_load --es demo_q "Ashke"; sleep 10; route demo_page --ez wavy_full true; sleep 10; route demo_sheet --es wavy_sheet queue; sleep 6 ;;
      equalizer) route main; sleep 8; dismiss; route demo_load --es demo_q "Ashke"; sleep 10; route demo_page --ez wavy_full true; sleep 10; route demo_sheet --es wavy_sheet eq; sleep 6 ;;
      langsheet) route main; sleep 8; dismiss; route demo_page --ei wavy_tab 2; sleep 8; tapOn "wavy-language-chip"; sleep 4 ;;
      miniplayer) route main; sleep 8; dismiss; route demo_load --es demo_q "Ashke"; sleep 12 ;;
      player)   route main; sleep 8; dismiss; route demo_load --es demo_q "Ashke"; sleep 10; route demo_page --ez wavy_full true; sleep 12 ;;
      playerc)  route main; sleep 8; dismiss; route demo_load --es demo_q "Ashke"; sleep 10; route demo_page --ez wavy_full true --es wavy_style classic; sleep 12 ;;
      playerm)  route main; sleep 8; dismiss; route demo_load --es demo_q "Ashke"; sleep 10; route demo_page --ez wavy_full true --es wavy_style modern; sleep 12 ;;
      # A title that really overflows its row, at every size: the exact string from his 26 Dec screenshot, and one
      # deliberately longer. The gate was green while the long title was cut mid-glyph, because no fixture had one.
      playertitle) route main; sleep 8; dismiss; route demo_load --es demo_q "Ashke"; sleep 10; route demo_page --ez wavy_full true --es wavy_title "\"Tu Meri Main Tera Main Tera Tu Meri - Title Track\""; sleep 12 ;;
      playerlong) route main; sleep 8; dismiss; route demo_load --es demo_q "Ashke"; sleep 10; route demo_page --ez wavy_full true --es wavy_title "\"Tu Meri Main Tera Main Tera Tu Meri - Title Track - Extended Club Mix - Remastered 2026 - From the film Baby John\""; sleep 12 ;;
      lyricsA)  route main; sleep 8; dismiss; route demo_lyrics --es wavy_lyrics a; sleep 14 ;;
      lyricsB)  route main; sleep 8; dismiss; route demo_lyrics --es wavy_lyrics b; sleep 14 ;;
      settings) route demo_page --es wavy_page "set:hub"; sleep 7 ;;
      wizard1)  route langpick; sleep 8 ;;
      wizard2)  route kindpick; sleep 8 ;;
      wizard3)  route demo_artistpick; sleep 9 ;;
      wizard4)  route nightpick; sleep 8 ;;
      wizard5)  route crowdpick; sleep 8 ;;
      card)     route demo_card; sleep 8 ;;
      stats)    route main; sleep 8; dismiss; route demo_page --ei wavy_tab 3 --es wavy_libchip "Stats"; sleep 8 ;;
      # A sheet left over from the previous screen can sit on top of this page and the capture then proves the sheet
      # (19 Dec gate: "Add to playlist" over Player and audio, read as "wrong screen"). Back closes any sheet first.
      # This one keeps coming back with the "Add to playlist" sheet restored on top of the page (two gates in a row).
      # The page opens, then the app's restore puts a sheet over it. So: route, check the page title is really there,
      # and if it is not, close whatever is on top and route again. Only then is the picture taken.
      settings_playback) for _pb in 1 2 3; do
          adb shell input keyevent 4 >/dev/null 2>&1; sleep 1
          route demo_page --es wavy_page "set:playback"; sleep 6
          adb shell uiautomator dump /sdcard/pb.xml >/dev/null 2>&1
          adb shell cat /sdcard/pb.xml 2>/dev/null | grep -q "Player and audio" && break
          echo "preflight: Player and audio not on screen at $SZ (attempt $_pb), closing what is on top"
        done; scrollTo "wavy-heart-target" ;;
    esac
    # The app has to be in the foreground when the picture is taken. In the 19 Dec gate one capture (stats at
    # 1280x588) landed on the Android launcher: the dump named nexuslauncher, the picture was the home screen, and the
    # same screen passed at the other three sizes. That reads as "wrong screen" and is not a layout defect, so the
    # foreground is checked here and the app is brought back once before anything is captured.
    for _try in 1 2; do
      case "$(adb shell dumpsys window 2>/dev/null | grep -m1 mCurrentFocus || true)" in *$P*) break ;; esac
      echo "preflight: $SCREEN at $SZ was not in the app, bringing it back"
      adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 6
    done
    waitLoaded; snap "${SCREEN}_$SZ"; dumpx "${SCREEN}_$SZ"; bars "${SCREEN}_$SZ"
    case $SCREEN in
      home) expect "wavy-home" "${SCREEN}_$SZ" ;;
      library) expect "wavy-library" "${SCREEN}_$SZ" ;;
      stats)   expect "wavy-stats" "${SCREEN}_$SZ" ;;
      # portrait scrolls this page to the row and asserts it; in landscape the harness swipe does not move the page at all
      # (three gate runs on 18 Dec: the capture stays at the top), so landscape asserts the page title instead and the row
      # is proven at the two portrait sizes, which are the ones his phone and tablet use.
      settings_playback) if [ "$SH" -gt "$SW" ]; then expect "wavy-heart-target" "${SCREEN}_$SZ"; else expect "Player and audio" "${SCREEN}_$SZ"; fi ;;
      search) expect "wavy-search-page" "${SCREEN}_$SZ" ;;
      podcasts) expect "Stories and Horror" "${SCREEN}_$SZ" ;;
      songpage) expect "Follow" "${SCREEN}_$SZ" ;;
      songmenu) expect "wavy-song-sheet" "${SCREEN}_$SZ" ;;
      songmenu_end) expect "wavy-song-sheet" "${SCREEN}_$SZ" ;;
      playeroptions) expect "wavy-player-options" "${SCREEN}_$SZ" ;;
      queue)    expect "wavy-queue" "${SCREEN}_$SZ" ;;
      equalizer) expect "wavy-equalizer" "${SCREEN}_$SZ" ;;
      langsheet) expect "wavy-lang-sheet" "${SCREEN}_$SZ" ;;
      miniplayer) expect "wavy-mini-player" "${SCREEN}_$SZ" ;;
      player)   expect "wavy-player" "${SCREEN}_$SZ" ;;
      playerc)  expect "wavy-player" "${SCREEN}_$SZ" ;;
      playerm)  expect "wavy-player" "${SCREEN}_$SZ" ;;
      playertitle) expect "wavy-player" "${SCREEN}_$SZ" ;;
      playerlong) expect "wavy-player" "${SCREEN}_$SZ" ;;
      lyricsA)  expect "alpha" "${SCREEN}_$SZ" ;;
      lyricsB)  expect "beta" "${SCREEN}_$SZ" ;;
      settings) expect "Search settings" "${SCREEN}_$SZ" ;;
      wizard1) expect "What are we playing" "${SCREEN}_$SZ" ;;
      wizard2) expect "What kind" "${SCREEN}_$SZ" ;;
      wizard3) expect "guest list" "${SCREEN}_$SZ" ;;
      wizard4) expect "Where in the night" "${SCREEN}_$SZ" ;;
      wizard5) expect "How many people" "${SCREEN}_$SZ" ;;
      card) expect "Humma" "${SCREEN}_$SZ" ;;
    esac
  done
done
adb shell wm size reset >/dev/null 2>&1; adb shell wm density reset >/dev/null 2>&1
ls -l "$D"
