#!/usr/bin/env bash
# Downloads what test-libs.txt lists into a folder, and checks it: test-libs.sh [FOLDER]. Does nothing when it is all there.
# The dev container has it built in. These files are for tests only and never go into the apps.
set -euo pipefail
list=$(cd "$(dirname "$0")" && pwd)/test-libs.txt to=${1:-${TEST_LIBS:-$HOME/.cache/switchback/test-libs}}
cmp -s "$list" "$to/done.txt" && exit 0
echo "Downloading the Android test libraries to $to"
new="$to.new.$$"; trap 'rm -rf "$new"' EXIT; mkdir -p "$new"
grep -v '^#' "$list" | awk '{print $2}' | (cd "$new" && xargs -P 6 -n 1 curl -fsSL --retry 3 -O)
grep -v '^#' "$list" | sed 's|  .*/|  |' | (cd "$new" && sha256sum --quiet -c -)
# An .aar is a zip with the classes in a jar of their own.
for a in "$new"/*.aar; do unzip -qp "$a" classes.jar > "${a%.aar}.jar"; rm "$a"; done
cp "$list" "$new/done.txt"; rm -rf "$to"; mv "$new" "$to"
