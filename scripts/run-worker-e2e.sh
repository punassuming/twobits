#!/usr/bin/env bash
# Runs the apps' Pro end-to-end tests against a local twobits-worker whose RevenueCat,
# OpenAI and shopping providers are faked. No real keys or accounts are used.
#
#   scripts/run-worker-e2e.sh [path-to-twobits-worker] [app ...]
#
# Defaults: ../twobits-worker next to this repo, and PriceDrop (the only app with e2e tests so far).
set -euo pipefail

repo_root="$(cd "$(dirname "$0")/.." && pwd)"
worker_dir="${1:-$repo_root/../twobits-worker}"
shift || true
apps=("$@")
if [ ${#apps[@]} -eq 0 ]; then apps=(price-drop); fi

port="${TWOBITS_WORKER_PORT:-8787}"
export TWOBITS_WORKER_URL="http://127.0.0.1:${port}"

if [ ! -f "$worker_dir/scripts/local-worker.js" ]; then
  echo "twobits-worker not found at $worker_dir (needs scripts/local-worker.js)" >&2
  exit 1
fi

PORT="$port" node "$worker_dir/scripts/local-worker.js" > "${TMPDIR:-/tmp}/twobits-local-worker.log" 2>&1 &
worker_pid=$!
trap 'kill "$worker_pid" 2>/dev/null || true' EXIT

for _ in $(seq 1 50); do
  if curl -s -o /dev/null "$TWOBITS_WORKER_URL"; then break; fi
  sleep 0.2
done

for app in "${apps[@]}"; do
  echo "== $app"
  (cd "$repo_root/apps/$app" && ./gradlew testDebugUnitTest --tests '*E2eTest' --no-daemon)
done
