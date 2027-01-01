#!/usr/bin/env bash
# Puts Peloton's own software back (see bike-before.txt). Red Rock, its riders and its rides stay installed.
set -euo pipefail
serial=$(adb devices -l | awk '/model:PLTN_TTR01/ && $2=="device" {print $1}')
[ "$(wc -w <<<"$serial")" -eq 1 ] || { echo "Expected exactly one connected Bike+. Check the cable and USB debugging."; exit 1; }
for p in com.onepeloton.affernetservice com.peloton.activity; do adb -s "$serial" shell pm enable "$p"; done
adb -s "$serial" shell cmd package set-home-activity com.peloton.launcher/.LauncherActivity
adb -s "$serial" reboot
