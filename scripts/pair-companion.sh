#!/usr/bin/env bash
# Tells the bike where the companion is and gives it the key, over the USB cable. Usage: scripts/pair-companion.sh [address]
# The address defaults to this computer on the home network. Start the companion first: scripts/install-companion.sh
set -euo pipefail
cd "$(dirname "$0")/.."
host=${1:-$(ip -4 route get 1.1.1.1 | sed -n 's/.* src \([0-9.]*\).*/\1/p')}
key=$HOME/.local/share/switchback/key
[ -s "$key" ] || { echo "Start the companion once first, so it can make its key."; exit 1; }
serial=$(adb devices -l | awk '/model:PLTN_TTR01/ && $2=="device" {print $1}')
[ "$(wc -w <<<"$serial")" -eq 1 ] || { echo "Expected exactly one connected Bike+."; exit 1; }
adb -s "$serial" shell am startservice -n com.redrock.ride/.RideService --es backup_url "http://$host:8787" --es backup_key "$(cat "$key")" >/dev/null
echo "Paired with http://$host:8787. The rider panel on the bike shows the last backup."
