#!/usr/bin/env bash
# Generates the JavaDoc HTML into docs/javadoc (open docs/javadoc/index.html).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
rm -rf docs/javadoc
javadoc -d docs/javadoc -sourcepath src/main/java -subpackages com.airtribe.meditrack \
  --release 17 -encoding UTF-8 -docencoding UTF-8 -charset UTF-8 -Xdoclint:all,-missing -quiet \
  -windowtitle 'MediTrack API' -doctitle 'MediTrack 1.0.0 - Clinic &amp; Appointment Management API'
echo "JavaDoc written to $ROOT/docs/javadoc/index.html"
