#!/usr/bin/env bash
#
# Runs the Phase 6 validation matrix and collects a self-describing, reproducible
# results bundle under `benchmarks-jvm/results/<label>/`:
#
#   environment.txt   the machine + JDK identity (see capture-env.sh)
#   footprint.md/tsv  exact retained-heap footprint (JOL), ours vs competitors
#   jmh-results.json  the authoritative JMH time matrix (fork 3, 5x1s + 5x1s)
#
# The JMH settings match the project methodology (@Fork 3, warmup 5x1s, measurement
# 5x1s, AverageTime). Key sets are seeded deterministically (seed 42) and shared
# across maps, so a rerun on the same hardware reproduces the numbers within noise.
#
# ## Pinned mode (Linux) — for citable numbers
#
# Pass a CPU core list as the second argument to pin the single-threaded comparison
# matrix (LongLong / IntInt / LoadFactor) to isolated cores with `taskset`, running
# the JMH jar directly so no Gradle daemon shares the cores. Prep the box first:
#
#   sudo cpupower frequency-set -g performance           # fix the governor
#   echo 1 | sudo tee /sys/devices/system/cpu/intel_pstate/no_turbo   # Intel: turbo off
#   # AMD: echo 0 | sudo tee /sys/devices/system/cpu/cpufreq/boost
#   # (ideally also boot with isolcpus=<cores> so nothing else is scheduled there)
#
# Then, e.g. pin to cores 2,3 (one for the benchmark thread, one for GC/JIT):
#
#   ./benchmarks-jvm/run-matrix.sh linux-pinned 2,3
#
# `environment.txt` records the governor, turbo state, and the pinned cores, so the
# bundle self-documents whether it was actually pinned. The multi-threaded
# read-scaling / mixed-load benchmarks are deliberately NOT part of the pinned run
# (they measure scaling and need all cores) — run those separately, unpinned.
#
# WARNING: the full matrix is long (roughly a few hours). For a quick check, run a
# filtered slice from the jar directly (see docs/benchmarking.md).
#
# Usage: ./benchmarks-jvm/run-matrix.sh [label] [cores]
set -euo pipefail

LABEL="${1:-local}"
CORES="${2:-}"
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"
OUT="$HERE/results/$LABEL"
mkdir -p "$OUT"

echo "==> Capturing environment into $OUT/environment.txt"
"$HERE/capture-env.sh" > "$OUT/environment.txt"
[ -n "$CORES" ] && printf 'benchmark_pinned_cores=%s\n' "$CORES" >> "$OUT/environment.txt"
cat "$OUT/environment.txt"

echo "==> Retained-heap footprint (JOL)"
"$ROOT/gradlew" :benchmarks-jvm:footprintReport --console=plain
cp "$HERE/build/reports/footprint/footprint.md" "$OUT/footprint.md"
cp "$HERE/build/reports/footprint/footprint.tsv" "$OUT/footprint.tsv"

if [ -n "$CORES" ] && command -v taskset >/dev/null 2>&1; then
    echo "==> JMH single-threaded matrix, PINNED to cores $CORES (this takes a while)"
    "$ROOT/gradlew" :benchmarks-jvm:jmhJar --console=plain
    jar="$(ls -t "$HERE"/build/libs/*-jmh.jar | head -1)"
    # The single-threaded comparison matrix only; JMH settings mirror the `jmh {}` block.
    taskset -c "$CORES" java -jar "$jar" "Matrix|LoadFactor" \
        -f 3 -wi 5 -i 5 -w 1s -r 1s \
        -rf json -rff "$OUT/jmh-results.json"
else
    if [ -n "$CORES" ]; then
        echo "==> 'taskset' not found; running UNPINNED via Gradle instead."
    fi
    echo "==> JMH time matrix via Gradle (authoritative; this takes a while)"
    "$ROOT/gradlew" :benchmarks-jvm:jmh --console=plain
    cp "$HERE/build/reports/jmh/results.json" "$OUT/jmh-results.json"
fi

echo "==> Done. Results bundle: $OUT"
ls -la "$OUT"
