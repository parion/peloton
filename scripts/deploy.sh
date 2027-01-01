#!/usr/bin/env bash
# Installs build/redrock.apk on the bike. Run on the computer the bike is plugged into, not in the container.
# Installing ends a ride in progress, so don't run it while someone is riding.
set -euo pipefail
cd "$(dirname "$0")/.."
serial=$(adb devices -l | awk '/model:PLTN_TTR01/ && $2=="device" {print $1}')
[ "$(wc -w <<<"$serial")" -eq 1 ] || { echo "Expected exactly one connected Bike+. Check the cable and USB debugging."; exit 1; }
adb -s "$serial" install -r build/redrock.apk
adb -s "$serial" shell appops set com.redrock.ride WRITE_SETTINGS allow   # the brightness slider in Settings
adb -s "$serial" shell input keyevent HOME   # the way the bike opens it, so there is only ever one copy of the screens
