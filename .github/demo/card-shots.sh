#!/bin/bash
# Portrait pictures of the result card and the wizard steps, on the APK named in .github/demo/apk_run.
mkdir -p dumps-card
P=com.wavy.app
snap(){ adb exec-out screencap -p > dumps-card/$1.png; }
route(){ adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route "$1" >/dev/null 2>&1; }
adb wait-for-device
for i in $(seq 1 80); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && break; sleep 3; done
sleep 8
adb install -r wavy.apk | tail -1
for pm in POST_NOTIFICATIONS BLUETOOTH_CONNECT RECORD_AUDIO; do adb shell pm grant $P android.permission.$pm 2>/dev/null; done
adb shell settings put global wavy_ci_demo 1
adb shell settings put global wavy_ci_card 1
adb shell cmd statusbar collapse
adb shell wm size 588x1280 >/dev/null 2>&1; adb shell wm density reset >/dev/null 2>&1; sleep 4
adb shell am force-stop $P >/dev/null 2>&1; sleep 2
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 10
adb shell am start -n com.wavy.app/com.wavy.music.wavy.WavyActivity --es wavy_widget_route demo_login --es demo_email "$DEMO_EMAIL" --es demo_pass "$DEMO_PASS" >/dev/null 2>&1
sleep 25
route main; sleep 8
# dismiss the update dialog if it is up
adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > /tmp/u.xml 2>/dev/null
XY=$(python3 .github/demo/tap.py "Later" 2>/dev/null); [ -n "$XY" ] && adb shell input tap $XY && sleep 3
snap "home_588x1280"
route demo_card; sleep 8
snap "card_588x1280"
adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > dumps-card/card_588x1280.xml 2>/dev/null
route set; sleep 8
snap "wizard1_588x1280"
adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > dumps-card/wizard1_588x1280.xml 2>/dev/null
route kindpick; sleep 8
snap "wizard2_588x1280"
adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > dumps-card/wizard2_588x1280.xml 2>/dev/null
adb shell wm size reset >/dev/null 2>&1; adb shell wm density reset >/dev/null 2>&1
ls -l dumps-card
