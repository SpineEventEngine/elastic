#!/usr/bin/env bash
#
# Runs the Phase 6 validation matrix and collects a self-describing, reproducible
# results bundle under `benchmarks-jvm/results/<label>/`:
#
#   environment.txt   the machine + JDK identity (see capture-env.sh)
#   footprint.md/tsv  exact retained-heap footprint (JOL), ours vs competitors
#   jmh-results.json  the authoritative JMH time matrix (fork 3, 5x1s + 5x1s)
#
# The JMH settings come from the `jmh {}` block in build.gradle.kts and match the
# project methodology (@Fork 3, warmup 5x1s, measurement 5x1s, AverageTime).
# Key sets are seeded deterministically (seed 42) and shared across maps, so a
# rerun on the same hardware reproduces the numbers within noise.
#
# WARNING: the full matrix is long (roughly a few hours on a quiet machine). Pin
# CPU frequency where you can, keep the machine otherwise idle, and record what
# you could not control — `environment.txt` prompts for exactly that. For a quick
# check, run a filtered slice from the jar directly (see docs/benchmarking.md).
#
# Usage: ./benchmarks-jvm/run-matrix.sh [label]
set -euo pipefail

LABEL="${1:-local}"
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"
OUT="$HERE/results/$LABEL"
mkdir -p "$OUT"

echo "==> Capturing environment into $OUT/environment.txt"
"$HERE/capture-env.sh" > "$OUT/environment.txt"
cat "$OUT/environment.txt"

echo "==> Retained-heap footprint (JOL)"
"$ROOT/gradlew" :benchmarks-jvm:footprintReport --console=plain
cp "$HERE/build/reports/footprint/footprint.md" "$OUT/footprint.md"
cp "$HERE/build/reports/footprint/footprint.tsv" "$OUT/footprint.tsv"

echo "==> JMH time matrix (authoritative; this takes a while)"
"$ROOT/gradlew" :benchmarks-jvm:jmh --console=plain
cp "$HERE/build/reports/jmh/results.json" "$OUT/jmh-results.json"

echo "==> Done. Results bundle: $OUT"
ls -la "$OUT"
