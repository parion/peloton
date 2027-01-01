#!/usr/bin/env bash
# Runs a command in the dev container without VS Code, e.g. scripts/dev.sh scripts/build.sh
set -euo pipefail
cd "$(dirname "$0")/.."
docker image inspect peloton-os-dev >/dev/null 2>&1 || docker build --platform linux/amd64 -t peloton-os-dev .devcontainer
exec docker run --rm --platform linux/amd64 --security-opt label=disable -u "$(id -u):$(id -g)" -e HOME=/tmp -v "$PWD":/w -w /w peloton-os-dev "$@"
