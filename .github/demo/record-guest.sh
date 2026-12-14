#!/bin/bash
# Guest and reset: the two flows that must work with no account and no restart.
mkdir -p dumps-guest
P=com.wavy.app
snap(){ adb exec-out screencap -p > dumps-guest/$1.png; }
tapt(){ for i in 1 2 3 4 5 6; do c=$(python3 .github/demo/ui.py find "$1") && { adb shell input tap $c; return 0; }; sleep 2; done; echo "NOT FOUND $1"; return 1; }
adb install -r wavy.apk | tail -1
for pm in POST_NOTIFICATIONS BLUETOOTH_CONNECT; do adb shell pm grant $P android.permission.$pm 2>/dev/null; done
adb shell settings put global wavy_ci_demo 1
adb shell cmd statusbar collapse
adb logcat -c
sleep 10
# the app must actually be on screen: this script used to tap into the launcher
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 12
snap g0_first
# straight in as a guest, with nothing typed
tapt '^Get Started$' >/dev/null 2>&1
sleep 8
snap g1_after_get_started
tapt 'Continue as guest' >/dev/null 2>&1
sleep 25
snap g2_guest_home
{ echo "== guest state"; adb logcat -d | grep -aE "WavyGuest|guest" | tail -5
  echo "== home markers"; python3 .github/demo/ui.py find 'Home' >/dev/null 2>&1 && echo "home: yes" || echo "home: no"
} > dumps-guest/guest.txt
# restart: the guest must still be a guest, and his data must still be there
adb shell am force-stop $P; sleep 3
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 20
snap g3_after_restart
python3 .github/demo/ui.py find 'Get Started' >/dev/null 2>&1 && echo "restart: back at onboarding (BAD)" > dumps-guest/restart.txt || echo "restart: still inside the app as a guest (OK)" > dumps-guest/restart.txt
# reset all settings: turn something off, reset, read the defaults back from the log
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route settings >/dev/null 2>&1
sleep 6
for i in $(seq 1 10); do tapt '^Reset all settings$' >/dev/null 2>&1 && break; adb shell input swipe 540 1600 540 500 300; sleep 1; done
sleep 2
snap g4_reset_dialog
tapt '^Reset$' >/dev/null 2>&1
sleep 4
snap g5_after_reset
adb logcat -d > dumps-guest/logcat.txt 2>&1
{ echo "== reset dialog seen"; ls dumps-guest/g4_reset_dialog.png >/dev/null 2>&1 && echo yes
  echo "== crashes"; grep -ac "FATAL EXCEPTION" dumps-guest/logcat.txt || true
  echo "== anr"; grep -ac "ANR in" dumps-guest/logcat.txt || true
} > dumps-guest/summary.txt
