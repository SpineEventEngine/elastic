# Phase 6 — Validation & release

**Status: IMPLEMENTED (validation harness + docs); release is human-gated.**
Branch `phase-6`. Green on JVM (the new benchmark module compiles and runs; the
footprint report and JMH matrix produce results and JSON). Part of the phased
[implementation plan](elastic-hashing-implementation-plan.md); see also
[`docs/benchmarking.md`](../../docs/benchmarking.md) and
[`docs/publishing.md`](../../docs/publishing.md).

## Goal

Publish with numbers that survive external scrutiny: the full comparative benchmark
matrix versus the standard library and the specialist primitive-map libraries,
memory footprint, reproducibility metadata, honest baseline-qualified positioning,
and the Maven Central publication runbook.

## What shipped

### The comparative matrix (`benchmarks-jvm`, raw JMH — JVM-only)

The four competitor libraries are JVM-only, so the matrix lives in the raw-JMH tier,
never on the published `elastic` module. Verified coordinates, all on the Java 17
toolchain: **fastutil 8.5.18**, **HPPC 0.10.0**, **Eclipse Collections 13.0.0**
(`-api` + impl), **Agrona 2.5.0**.

- `CompetitorAdapters.kt` — a `LongLongCell` / `IntIntCell` interface presenting our
  map, boxed `HashMap`, and the four competitors behind one monomorphic type, each
  pre-sized **in its own units** (the Phase 1 fairness rule). Handles the per-library
  quirks: fastutil's settable `defaultReturnValue`, HPPC's fixed-0 absent value,
  Eclipse's `void put` / `removeKey` / `java.util.Map`-free API, Agrona's mandatory
  `missingValue` sentinel and its `java.util.Map`-implementing `size` **property**.
- `LongLongMatrixBenchmark` / `IntIntMatrixBenchmark` — `@Param impl × size × dist`
  over ops `lookupHit` (random-access), `lookupMiss`, `insertPresized`,
  `insertGrowing`, `churn`. A **correctness gate in `@Setup`** (the hit-sum must equal
  the key-sum) refuses to benchmark a miswired adapter. **No `iterate` op**: our
  primitive-value maps expose no non-boxing traversal (DP-10 lean surface), so a fair
  head-to-head cannot include it — the gap is a tracked follow-up.
- `LoadFactorBenchmark` — lookup cost vs load factor `{0.50…0.99}` for the two
  competitors that can be *held* at a high load (fastutil, HPPC; their LF tunes to
  0.99). Ours (fixed `7/8`) and `HashMap` (`0.75`) cannot be held at an arbitrary load
  and are fixed reference points; Agrona is excluded (its LF is capped at 0.9, so it
  cannot reach the ≥0.95 points — a limitation the pre-merge smoke caught). The ≈0.99
  regime belongs to the paper structures, gated by their own probe-count specs.
  Capacity is pinned at `2^20` and the fill count chosen to hit the target load; every
  invocation does the same `2^20` lookups, so scores are load-comparable.
- `MatrixKeys.kt` — the `DENSE` and `CLUSTERED` key sets (the latter mandated by the
  fairness gate) and the fixed-seed shuffle. The `Int` `CLUSTERED` stride is milder
  than the `Long` one because a hard-collision key set is not constructible in-range
  for 32-bit keys at a million entries.

### The footprint report (JOL)

`FootprintReport.kt` (`main()` in the jmh source set, `./gradlew
:benchmarks-jvm:footprintReport`) measures the exact retained heap of every map, built
raw (no adapter wrapper), pre-sized in its own units at `n = 229_376` (the `7/8` load
of a `2^18` table), and writes Markdown + TSV. Deterministic; the `Long→Long` figure
reproduces the committed Phase 1 measurement exactly.

### Reproducibility harness

- `capture-env.sh` — JDK/OS/CPU/RAM and, critically, whether CPU frequency was pinned;
  portable across macOS (dev) and Linux (CI).
- `run-matrix.sh <label>` — captures the environment, runs the footprint report and
  the authoritative JMH matrix (`@Fork 3`, `5×1s` + `5×1s`), and collects a
  self-describing bundle under `benchmarks-jvm/results/<label>/`.
- Seeds are fixed (seed 42) and shared across maps; documented.
- Committed indicative bundle: `benchmarks-jvm/results/m4max-indicative/`.

## Results (measured)

- **Memory — decisive, and the strongest portable result.** Retained B/entry at
  `n = 229_376` (ratios from exact retained totals): `LongLongMap` **19.4** (**4.59×**
  smaller than `HashMap` 89.1, and **~1.9×** smaller than the four competitors, all
  36.6); `IntIntMap` **10.3** (**7.11×** smaller than `HashMap` 73.1, **~1.8×** smaller
  than the competitors, all 18.3). Ours is more compact than *even the specialist
  primitive libraries*, from packing key+value+1 control byte at `7/8` load.
- **Time — distribution robustness is the headline** (qualitative; absolute ms are
  hardware-specific and deferred to a pinned run). `1M` `lookupHit`, M4 Max, indicative:
  `OURS` is flat across `DENSE` (9.9 ms) → `CLUSTERED` (10.2 ms), while `FASTUTIL`
  degrades ~5× (7.7 → 36 ms) and `ECLIPSE` ~6× (2.0 → 13 ms). On dense keys Eclipse's
  weak spread wins (contiguous, cache-resident); on adversarial keys our `fmix64`
  finalizer makes `OURS` the fastest. A dense-only view would have inverted the
  conclusion — the fairness gate's adversarial mandate earned its keep.
- **vs `HashMap` (the committed gate):** met — faster at scale on lookup and presized
  insert, and far more compact, per `performance-goals.md`.

## Split out to Phase 7 (authoritative benchmarks & release)

Two human-gated jobs were moved out of this phase so the validation work could land
without waiting on hardware or credentials — they are separate jobs (configuring a
pinned box, publishing) from writing the harness. See the plan's **Phase 7**.

- **Authoritative pinned-hardware benchmark run** — the absolute time numbers need a
  *pinned* Linux box (Apple Silicon cannot be pinned). `run-matrix.sh <label> <cores>`
  has the `taskset` pinned mode; the step-by-step runbook is
  **[issue #12](https://github.com/SpineEventEngine/elastic/issues/12)**. Memory is
  already authoritative and needs no rerun.
- **Maven Central publication** — deliberately not executed: irreversible, and needs a
  signing key, a Portal token, a claimed `io.spine` namespace, a **non-SNAPSHOT**
  version, and explicit wiring (it is not a Spine-convention destination). Runbook:
  [`docs/publishing.md`](../../docs/publishing.md); the `elastic` module registers no
  publication tasks yet, so wiring them (safe to validate locally with
  `publishToMavenLocal`) is the first release task.

## Decisions

- **Competitors are a reference ceiling, not a success gate.** fastutil/HPPC are
  co-fastest among classic open-addressing libs; we do not claim to beat them on raw
  dense lookup. The committed baseline is the standard library. Differentiators:
  memory, distribution robustness, multiplatform reach.
- **Competitor libs confined to `benchmarks-jvm/jmh`** — benchmark-only, JVM-only,
  never a dependency of the published module. Versions pinned inline (not the
  `io.spine.dependency.*` catalog) as one-off measurement peers.
- **Absolute time numbers are not committed as headline figures** — only the
  ratios/robustness that survive the unpinned-hardware caveat. Authoritative absolute
  numbers require a pinned-hardware `run-matrix.sh` run.

## Open follow-ups

- Non-boxing `forEach` on the primitive-value maps (closes the `iterate` gap; a chip
  was spawned during this phase).
- Kotlin/KSP pin (2.3.21) no longer has a rationale (codegen is template-based); an
  upgrade is a separate task.

The two release-gated jobs — the pinned-hardware authoritative run
([issue #12](https://github.com/SpineEventEngine/elastic/issues/12)) and Maven Central
publication — are **Phase 7**, covered in *Split out to Phase 7* above.
