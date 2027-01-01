#!/usr/bin/env bash
# Records the USB traffic between Switchback and the Bike+ into test/captures, for tests without the bike.
# Run on the computer the bike is plugged into:  scripts/record-bike.sh [seconds] [name]
# The app reopens its link to the bike at the start, so readings stop for a moment. This never moves the motor itself.
set -euo pipefail
cd "$(dirname "$0")/.."
seconds=${1:-300} name=${2:-ride-$(date +%Y%m%d-%H%M)}
[[ $seconds =~ ^[0-9]+$ ]] && [ "$seconds" -ge 1 ] && [ "$seconds" -le 1800 ] || { echo "Seconds must be 1 to 1800."; exit 1; }
[[ $name =~ ^[A-Za-z0-9._-]+$ ]] || { echo "Use letters, digits, dots and dashes in the name."; exit 1; }
[ ! -e "test/captures/$name.txt" ] || { echo "test/captures/$name.txt exists already."; exit 1; }
serial=$(adb devices -l | awk '/model:PLTN_TTR01/ && $2=="device" {print $1}')
[ "$(wc -w <<<"$serial")" -eq 1 ] || { echo "Expected exactly one connected Bike+. Check the cable and USB debugging."; exit 1; }
dir=/sdcard/Android/data/com.redrock.ride/files
newest() { adb -s "$serial" shell "ls -t $dir/usb-*.txt 2>/dev/null" </dev/null | tr -d '\r' | head -n 1; }
before=$(newest || true)
adb -s "$serial" shell am startservice -n com.redrock.ride/.RideService --ei usb_log "$seconds" >/dev/null
sleep 3
file=$(newest || true)
[ -n "$file" ] && [ "$file" != "$before" ] || { echo "No recording started. Is this version of Switchback on the bike (scripts/deploy.sh)?"; exit 1; }
cat <<T
Recording for $seconds seconds. For a useful one:
  1. sit still for 20 seconds
  2. pedal steadily at about 60, 80 and 100 rpm, 30 seconds each
  3. keep about 80 rpm and go from low to high resistance and back with the buttons on screen, then with the knob
  4. stop pedalling and let it run out
T
sleep "$seconds"
mkdir -p test/captures
raw=$(mktemp -d); trap 'rm -rf "$raw"' EXIT
adb -s "$serial" pull "$file" "$raw/tape.txt"
python3 scripts/mask_tape.py "$raw/tape.txt" "test/captures/$name.txt"   # the controller sends its serial numbers in every frame
echo "Look at it with: java Build.java replay test/captures/$name.txt"
