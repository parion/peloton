#!/usr/bin/env bash
# Checks, tests and builds everything into build/redrock.apk and build/phone.apk. Run in the container, or from the host: scripts/dev.sh scripts/build.sh
set -euo pipefail
cd "$(dirname "$0")/.."
[ -d web/node_modules ] || (cd web && npm ci --ignore-scripts)
pids=(); logs=$(mktemp -d); trap 'rm -rf "$logs"' EXIT
step() { local n=$1; shift; ("$@") >"$logs/$n" 2>&1 & pids+=("$!:$n"); }
step types   npm --prefix web run -s check
step tests   npm --prefix web run -s test
step bundle  npm --prefix web run -s bundle
step backup  python3 companion/test_server.py
step limits  java Build.java test
fail=0
for p in "${pids[@]}"; do if wait "${p%%:*}"; then echo "ok    ${p#*:}"; else echo "FAIL  ${p#*:}"; cat "$logs/${p#*:}"; fail=1; fi; done
[ $fail = 0 ] || exit 1
java Build.java
