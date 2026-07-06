# Benchmark results

Committed result bundles from the Phase 6 validation matrix. Each subdirectory is one
run on one machine, self-described by its `environment.txt`. See
[`docs/benchmarking.md`](../../docs/benchmarking.md) for the method and
[`../run-matrix.sh`](../run-matrix.sh) for how a bundle is produced.

## Layout

```
<label>/
  environment.txt    JDK + OS + CPU + whether CPU frequency was pinned
  footprint.md/tsv   exact retained-heap footprint (JOL), deterministic
  jmh-results.json   the JMH time matrix (authoritative runs only)
  *.md               human-readable summaries
```

## Bundles

- **`m4max-indicative/`** — Apple M4 Max, Corretto 17, an **unpinned dev machine**.
  The **footprint numbers are authoritative** (JOL is deterministic and
  hardware-independent); the **time numbers are indicative only** (turbo / P-E
  scheduling not controllable) and are kept for their *distribution-robustness ratio*,
  not their absolute values.

## Adding an authoritative run

Run `../run-matrix.sh <label>` on a machine where you can pin CPU frequency and keep
the box idle, then commit the resulting `benchmarks-jvm/results/<label>/`. State in
`environment.txt` (it prompts for this) exactly what you could and could not control.
