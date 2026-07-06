[![arXiv][arxiv-badge]][arxiv-abs]
[![Ubuntu build][ubuntu-build-badge]][gh-actions]
[![codecov][codecov-badge]][codecov] &nbsp;
[![license][license-badge]][license]

# elastic

A Kotlin Multiplatform library of high-performance hash-table data structures.

The library pursues two deliberately separate goals:

1. **A provable speed win** — primitive-specialized, SwissTable-style
   open-addressing maps (leading with `Long → V`) that are faster and far more
   compact than the platform standard-library maps, by eliminating key and value
   boxing.
2. **A research contribution** — the first credible JVM/Kotlin clean-room
   implementation of **Elastic Hashing** and **Funnel Hashing** (Farach-Colton,
   Krapivin & Kuszmaul, [arXiv:2501.02305][paper], 2025), positioned not as a
   general-purpose fast map but as bounded-worst-case specialists for very high
   load factors (≈0.99).

The baseline this project commits to beating is the *platform standard library*
(boxed `java.util.HashMap`; the Kotlin/Native `HashMap`) — not best-in-class
native maps like abseil or Rust `hashbrown`, which are out of reach from common
Kotlin. The win comes from boxing elimination and is gated on primitive keys.

**Targets:** JVM and Kotlin/Native (`macosArm64`, `linuxX64`, `linuxArm64`,
`mingwX64`, `iosArm64`, `iosSimulatorArm64`). JS and Wasm are deferred.

## Status

The roadmap ships the speed win first and frames the namesake structures
honestly. See [`docs/project.md`](docs/project.md) and the phased
[implementation plan](.agents/tasks/elastic-hashing-implementation-plan.md) for
detail.

- **Phase 0 — complete.** Foundation, two-tier benchmark harness, and the
  `(n, δ)` sizing formulas from the paper, cross-checked against an external
  oracle.
- **Phase 1 — complete.** Two primitive-keyed maps shipped:
  - `SwissLongMap<V>` — a SwissTable/`hashbrown`-style `Long → V` map (no key
    boxing; object values).
  - `LongLongMap` — the fully primitive `Long → Long` specialization (neither
    key nor value boxed).

  Measured against `HashMap<Long, Long>`, `LongLongMap` retains **~4.7× less
  heap** and is **~2× faster on random-access lookup at 1M entries**
  (`SwissLongMap`: ~2.3× less heap).
- **Phase 2 — complete.** `FunnelLongMap<V>` — a clean-room funnel-hashing map
  (the first faithful JVM/KMP port), positioned as a bounded-worst-case
  specialist for very high load factors.
- **Phase 3 — complete.** `ElasticLongMap<V>` — the non-greedy namesake, with
  the paper's three-case insertion and an `O(1)`-amortized insertion probe
  bound asserted in CI.
- **Phase 4 — complete.** `SingleWriterSwissLongMap<V>` — the single-writer /
  multi-reader variant with lock-free, bounded-step readers; linearizable
  key-addressed operations, verified with Lincheck.
- **Phase 5 — complete.** The Swiss specialization matrix and interop views:
  - The 2×4 matrix — keys `{Long, Int}` × values `{V, Long, Int, Double}` —
    generated from templates by the `codegen` module: `SwissIntMap<V>`,
    `LongIntMap`, `LongDoubleMap`, `IntIntMap`, `IntLongMap`, `IntDoubleMap`
    join the Phase-1 pair, which is now generated from the same templates.
    A drift gate in `check` keeps the checked-in sources honest.
  - Opt-in boxed `MutableMap` views: `asMutableMap()` on the boxed-value maps
    (fail-fast iteration) and on `SingleWriterSwissLongMap` (weakly consistent
    snapshot iteration).
- **Phase 6 — validation harness complete; release is human-gated.** The
  comparative benchmark matrix versus the standard library and the specialist
  primitive-map libraries (fastutil, HPPC, Eclipse Collections, Agrona), the
  exact-footprint report, and the reproducibility harness are in place; see
  [`docs/benchmarking.md`](docs/benchmarking.md). Two measured headlines:
  - **Memory:** `LongLongMap` retains **19.4 B/entry** — **4.59×** less than boxed
    `HashMap<Long, Long>` (89.1) and **~1.9× less than every primitive competitor**
    (36.6 B/entry each); `IntIntMap` is **10.3 B/entry** (**7.11×** vs `HashMap`,
    **~1.8×** vs competitors at 18.3 B/entry). Ratios are from exact JOL retained
    totals.
  - **Distribution robustness:** on out-of-cache random lookup our `fmix64`
    finalizer keeps `LongLongMap` flat between dense and adversarial (clustered)
    keys, where fastutil degrades ~5× and Eclipse ~6× — so ours is the *fastest*
    under adversarial keys.

  Maven Central publication is deliberately deferred (it is irreversible and needs
  signing keys, a Portal token, and a non-SNAPSHOT version); the runbook is
  [`docs/publishing.md`](docs/publishing.md).

## Modules

- `elastic` — the Kotlin Multiplatform library; public API in `io.spine.elastic`.
- `benchmarks` — the portable benchmark harness (`kotlinx-benchmark`, JVM + Native).
- `benchmarks-jvm` — raw-JMH JVM benchmarks (multi-threaded read-scaling and
  mixed-load runs the portable harness cannot express).
- `codegen` — the template-substitution generator behind the specialization
  matrix; `./gradlew :elastic:generateSwissMaps` regenerates the checked-in
  sources, and `:elastic:verifyGeneratedSwissMaps` (part of `check`) fails
  the build on drift.

## Submodules

- `config` — shared repository configuration.

[arxiv-badge]: https://img.shields.io/badge/arxiv%20paper-2501.02305-b31b1b.svg
[arxiv-abs]: https://arxiv.org/abs/2501.02305
[paper]: https://arxiv.org/pdf/2501.02305
[gh-actions]: https://github.com/SpineEventEngine/elastic/actions
[ubuntu-build-badge]: https://github.com/SpineEventEngine/elastic/actions/workflows/build-on-ubuntu.yml/badge.svg
[codecov]: https://codecov.io/gh/SpineEventEngine/elastic
[codecov-badge]: https://codecov.io/gh/SpineEventEngine/elastic/branch/master/graph/badge.svg
[license-badge]: https://img.shields.io/badge/license-Apache%20License%202.0-blue.svg?style=flat
[license]: https://www.apache.org/licenses/LICENSE-2.0
