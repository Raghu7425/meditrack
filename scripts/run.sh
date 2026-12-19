#!/usr/bin/env bash
# Runs MediTrack (builds first if needed). Arguments are passed to the application, e.g.:
#   ./scripts/run.sh --seed
#   ./scripts/run.sh --loadData
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
if [ ! -f "$ROOT/out/com/airtribe/meditrack/Main.class" ]; then
  "$ROOT/scripts/build.sh"
fi
exec java -cp "$ROOT/out" com.airtribe.meditrack.Main "$@"
