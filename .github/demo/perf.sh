#!/usr/bin/env bash
# Numbers, not adjectives: cold start, jank and memory for one build, measured the same way every time.
set -u
PKG=com.wavy.app   # the id the APK workflow builds with (METROLIST_APPLICATION_ID)
OUT=/tmp/perf.txt
: > $OUT

adb wait-for-device
adb shell input keyevent 82 >/dev/null 2>&1 || true
echo "install: $(adb install -r -g wavy.apk 2>&1 | tail -2)" >> $OUT
echo "apk: $(md5sum wavy.apk | cut -d' ' -f1) $(stat -c%s wavy.apk) bytes" >> $OUT

echo "packages: $(adb shell pm list packages | grep -c meld) matching meld" >> $OUT
COMP=$(adb shell cmd package resolve-activity --brief $PKG | tail -1 | tr -d '\r')
echo "launch component: $COMP" >> $OUT
if [ -z "$COMP" ] || [ "${COMP:0:2}" = "No" ]; then COMP="$PKG/com.metrolist.music.MainActivity"; fi
# cold start, three times, report all three and the median
for i in 1 2 3; do
  adb shell am force-stop $PKG
  sleep 2
  RAW=$(adb shell am start -W -n "$COMP" 2>&1)
  T=$(echo "$RAW" | awk '/TotalTime:/ {print $2}')
  echo "cold_start_$i: ${T}ms" >> $OUT
  if [ -z "$T" ]; then echo "  start said: $(echo "$RAW" | tr '\n' ' ' | head -c 300)" >> $OUT; fi
done
adb logcat -d -t 200 | grep -iE "meld|metrolist" | tail -15 >> $OUT 2>/dev/null || true

# jank: reset the frame stats, drive the app for a while, then read them
adb shell dumpsys gfxinfo $PKG reset >/dev/null
adb shell input swipe 540 1600 540 600 300; sleep 1
adb shell input swipe 540 1600 540 600 300; sleep 1
adb shell input swipe 540 600 540 1600 300; sleep 1
adb shell input keyevent 3; sleep 2
adb shell dumpsys gfxinfo $PKG | grep -E "Total frames rendered|Janky frames|50th percentile|90th percentile|95th percentile|99th percentile" >> $OUT

# memory after the app has been used
adb shell am start -n $PKG/com.metrolist.music.MainActivity >/dev/null 2>&1; sleep 6
adb shell dumpsys meminfo $PKG | grep -E "TOTAL PSS|TOTAL RSS|Java Heap|Native Heap" >> $OUT
adb exec-out screencap -p > /tmp/perf_after.png 2>/dev/null || true

cat $OUT
mkdir -p perf
cp $OUT perf/perf.txt 2>/dev/null || true
cp /tmp/perf_after.png perf/ 2>/dev/null || true
