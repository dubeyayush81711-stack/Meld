#!/usr/bin/env bash
# One boot, several conditions: the only way to compare memory honestly is inside the same emulator
# session, because a fresh boot has a different cache and the numbers move by more than the change.
set -u
PKG=com.wavy.app
OUT=/tmp/perf.txt
: > $OUT

adb wait-for-device
adb shell input keyevent 82 >/dev/null 2>&1 || true
echo "install: $(adb install -r -g wavy.apk 2>&1 | tail -1)" >> $OUT
echo "apk: $(md5sum wavy.apk | cut -d' ' -f1) $(stat -c%s wavy.apk) bytes" >> $OUT
COMP=$(adb shell cmd package resolve-activity --brief $PKG | tail -1 | tr -d '\r')
if [ -z "$COMP" ] || [ "${COMP:0:2}" = "No" ]; then COMP="$PKG/com.metrolist.music.MainActivityAlias"; fi
echo "component: $COMP" >> $OUT

pss() { adb shell dumpsys meminfo $PKG | awk '/TOTAL PSS/ {print $3}'; }
native() { adb shell dumpsys meminfo $PKG | awk '/Native Heap/ {print $3; exit}'; }
snap() { echo "$1: pss=$(pss)KB native=$(native)KB" >> $OUT; }

# a warm launch first, so the cold-start numbers below are not paying for a first-ever start
adb shell am start -W -n "$COMP" >/dev/null 2>&1; sleep 4; adb shell am force-stop $PKG; sleep 2

for i in 1 2 3; do
  adb shell am force-stop $PKG
  sleep 2
  T=$(adb shell am start -W -n "$COMP" 2>&1 | awk '/TotalTime:/ {print $2}')
  echo "cold_start_$i: ${T}ms" >> $OUT
done
sleep 6
snap "app_open_no_set"

# frame stats over a fixed script, with a longer window so the sample is the app and not the splash
adb shell dumpsys gfxinfo $PKG reset >/dev/null
for n in 1 2 3; do adb shell input swipe 540 1600 540 600 300; sleep 1; done
for n in 1 2 3; do adb shell input swipe 540 600 540 1600 300; sleep 1; done
adb shell dumpsys gfxinfo $PKG | grep -E "Total frames rendered|Janky frames|50th percentile|90th percentile" >> $OUT

# is memory growing while the app just sits there? six samples over thirty seconds
for i in 1 2 3 4 5 6; do sleep 5; snap "idle_$((i*5))s"; done

# a real set playing on the two decks, then stopped: the only way to see what a deck costs
adb shell settings put global wavy_ci_demo 1 >/dev/null 2>&1
adb shell am start -n "$COMP" -e wavy_widget_route demo_deck >/dev/null 2>&1
sleep 8;  snap "set_playing_8s"
sleep 12; snap "set_playing_20s"
sleep 14; snap "set_after_handover"
adb shell am start -n "$COMP" -e wavy_widget_route demo_deck_stop >/dev/null 2>&1
sleep 6;  snap "set_stopped_6s"
sleep 10; snap "set_stopped_16s"
adb logcat -d -t 400 | grep -E "WavySet.*(blend|crossfade|cue waits|stopped|load )" | tail -12 >> $OUT

# and the app itself closed
adb shell am force-stop $PKG
sleep 3
echo "after_force_stop: pss=$(pss)KB" >> $OUT
adb shell dumpsys meminfo | grep -E "Total PSS|Used RAM" >> $OUT

cat $OUT
mkdir -p perf && cp $OUT perf/perf.txt
