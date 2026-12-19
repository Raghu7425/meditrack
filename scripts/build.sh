#!/usr/bin/env bash
# Compiles MediTrack into ./out with plain javac (no build tool needed).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
rm -rf out
mkdir -p out
find src/main/java -name '*.java' > out/sources.txt
javac --release 17 -encoding UTF-8 -Xlint:all -d out @out/sources.txt
echo "Compiled $(wc -l < out/sources.txt | tr -d ' ') source files into $ROOT/out"
