#!/usr/bin/env bash
# Checks, tests and builds everything into build/redrock.apk and build/phone.apk. Run in the container, or from the host: scripts/dev.sh scripts/build.sh
# --no-tests only builds: for when CI (.github/workflows/test.yml) has passed on the same commit.
set -euo pipefail
cd "$(dirname "$0")/.."
[ web/node_modules/.package-lock.json -nt web/package-lock.json ] || (cd web && npm ci --ignore-scripts)
if [ "${1:-}" = --no-tests ]; then npm --prefix web run -s bundle; exec java Build.java; fi
.devcontainer/test-libs.sh
pids=(); logs=$(mktemp -d); trap 'rm -rf "$logs"' EXIT
step() { local n=$1; shift; ("$@") >"$logs/$n" 2>&1 & pids+=("$!:$n"); }
step types   npm --prefix web run -s check
step tests   npm --prefix web run -s test
# The screens are tested in a browser, which needs the bundle first.
step screens bash -c "npm --prefix web run -s bundle && npm --prefix web run -s screens"
step backup  python3 companion/test_server.py
step bike    java Build.java test
step android java Build.java android
fail=0
for p in "${pids[@]}"; do if wait "${p%%:*}"; then echo "ok    ${p#*:}"; else echo "FAIL  ${p#*:}"; cat "$logs/${p#*:}"; fail=1; fi; done
[ $fail = 0 ] || exit 1
java Build.java
