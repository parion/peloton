#!/usr/bin/env bash
# Installs the phone app and connects it to the companion. Run it on the computer the phone is plugged into, not in the container.
#   scripts/pair-phone.sh                 the companion runs on this computer
#   scripts/pair-phone.sh user@server     the companion runs on another one, reached over ssh
# A second argument sets the companion's address, if the one found is wrong. Build first, and run scripts/install-companion.sh
# on the companion's computer so it is up to date. Needs Android 14 or newer with USB debugging on.
set -euo pipefail
cd "$(dirname "$0")/.."
[ -s build/phone.apk ] || { echo "build/phone.apk is missing. Run scripts/build.sh first."; exit 1; }
there() { if [ -n "$server" ]; then ssh "$server" "$1"; else bash -c "$1"; fi; }   # on the companion's computer
server=${1:-}
[ -z "$server" ] || ssh "$server" true || { echo "Could not log in to $server over ssh, see above. On that computer, ssh has to be switched on."; exit 1; }
key=$(there 'cat "$HOME/.local/share/switchback/phone-key"') || { echo "No key for the phone. Run scripts/install-companion.sh once more on the companion's computer, so the new companion makes it."; exit 1; }
[[ $key =~ ^[0-9a-f]{64}$ ]] || { echo "The phone's key looks wrong."; exit 1; }
host=${2:-$(there 'ip -4 route get 1.1.1.1' | sed -n 's/.* src \([0-9.]*\).*/\1/p')}
[ -n "$host" ] || { echo "Could not find the companion's address. Give it as the second argument."; exit 1; }
serial=$(adb devices -l | awk '!/model:PLTN_TTR01/ && $2=="device" {print $1}')
[ "$(wc -w <<<"$serial")" -eq 1 ] || { echo "Expected exactly one connected phone. Check the cable and USB debugging."; exit 1; }
adb -s "$serial" install -r build/phone.apk
out=$(adb -s "$serial" shell am broadcast --include-stopped-packages -n com.redrock.phone/com.redrock.ride.PhonePair --es url "http://$host:8787" --es key "$key")
grep -q 'data="paired"' <<<"$out" || { echo "The phone did not take the key."; exit 1; }
adb -s "$serial" shell am start -n com.redrock.phone/com.redrock.ride.PhoneActivity >/dev/null
echo "Paired with http://$host:8787. Allow access on the phone and choose your name."
