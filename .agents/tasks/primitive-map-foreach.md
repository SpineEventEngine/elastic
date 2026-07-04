# Task: non-boxing `forEach` for the Swiss map matrix

**Status:** implemented & verified (`:elastic:check` green) · **Opened:** 2026-07-04 · **Surfaced by:** Phase 6 benchmark work

## Goal

Give the primitive-value maps (`LongLongMap`, `LongIntMap`, `LongDoubleMap`,
`IntIntMap`, `IntLongMap`, `IntDoubleMap`) a non-boxing traversal API — the one
capability every competitor primitive-map library offers (fastutil `forEach`,
HPPC cursors, Eclipse `forEachKeyValue`, Agrona `longForEach`) and the reason the
comparative `iterate` benchmark op currently cannot include our maps. Add the
same to the boxed-value maps (`SwissLongMap`, `SwissIntMap`) where it composes
cleanly.

## Design decision (settled)

Callback shape: **a generated top-level `public fun interface` per cell**,
mirroring the house style of `LongHasher`/`IntHasher` (and the fastutil/Agrona
`…Consumer` convention). A plain `(K, V) -> Unit` was rejected: it erases to
`Function2`, whose `invoke` boxes each primitive — the exact cost this library
exists to eliminate. A public `inline fun` was rejected: it may not touch the
`private tables` or the `internal object Swar`, so it cannot be a published
entry point. `forEach` is therefore a **member** (not an extension), because it
needs that private/internal state.

- Primitive cells: `%K%%V%Consumer` with `fun accept(key: %K%, value: %V%)`
  (e.g. `LongLongConsumer`, `IntDoubleConsumer`) — both key and value unboxed.
- Boxed cells: `%K%ObjectConsumer<V>` with `fun accept(key: %K%, value: V)`
  (`LongObjectConsumer<V>`, `IntObjectConsumer<V>`) — primitive key unboxed; the
  value is already an object.
- Each `Consumer` is **co-located in the same generated file as its map**,
  following the `LongHasher.kt` precedent (an interface + a related free
  declaration share one file; the class matching the filename keeps
  `MatchingDeclarationName` satisfied).

Iteration-safety contract: documented as "must not be structurally modified
during the walk" (undefined behavior otherwise), matching `java.util.Map.forEach`
and the maps' existing "single-threaded, concurrent mutation undefined" stance.
No fail-fast guard: the primitive maps carry no `modCount`, and adding one would
tax the allocation-free hot path — against the maps' core promise. `forEach`
itself allocates nothing; it reuses the existing full-lane control-word walk
(`Swar.matchFull → firstLane → clearLowest`) already in `rehashOrGrow` /
`containsValue`.

## Files

Production templates (regenerate after):
- `codegen/.../template/PrimitiveMap.kt.tpl` — add `forEach` member after
  `clear()`; add the `%K%%V%Consumer` interface after the class; bump the
  `@Suppress("TooManyFunctions")` note (11 → 12 own-API functions).
- `codegen/.../template/SwissMap.kt.tpl` — add `forEach` member after
  `asMutableMap()`; add `%K%ObjectConsumer<V>` after the class; bump the
  `@Suppress("TooManyFunctions")` note (11 → 12).

Test templates:
- `codegen/.../template/PrimitiveMapSpec.kt.tpl` — add a `forEach` visits-once test.
- `codegen/.../template/PrimitiveMapPropertiesSpec.kt.tpl` — add a randomized
  `forEach`-vs-model property.
- `codegen/.../template/SwissMapViewSpec.kt.tpl` — add a boxed `forEach` test.

Hand-written frozen-oracle mirrors (must track the templates test-for-test):
- `elastic/.../LongLongMapSpec.kt` — mirror the visits-once test, specialized to `(Long, Long)`.
- `elastic/.../LongLongMapPropertiesSpec.kt` — mirror the property.

Regeneration: `./gradlew :elastic:generateSwissMaps` rewrites the 6 primitive
maps, 2 boxed maps, and the generated specs.

## Benchmark op (added)

The `iterate` op now exists so the Phase 6 matrix can include our maps
(`benchmarks/src/commonMain/.../*Benchmark.kt`, compiles clean on JVM + Native):
- `LongLongMapBenchmark.iterate` — unboxed `Long → Long` via `forEach`.
- `SwissLongMapBenchmark.iterate` — unboxed key, boxed value (the gradient middle).
- `StdlibHashMapBenchmark.iterate` — boxed `HashMap<Long, Long>` baseline, the
  partner for both Long-axis maps.
- `IntIntMapBenchmark.iterate` / `iterateBoxed` — self-contained primitive-vs-boxed.

Each sums `key xor value` into a primitive sink consumed once through the
`Blackhole`; the boxed arms iterate via entry destructuring (`{ (k, v) -> … }`) so
the call resolves on Native, not just the JVM `BiConsumer` overload. The one-time
captured-sink `Ref` is symmetric across arms, so the measured delta is the
per-entry boxing. Elastic/Funnel/SingleWriter benchmarks are untouched.

## Out of scope (deliberately)

- Running the JMH matrix on pinned hardware and publishing numbers — Phase 6.
- `forEach` on the `OpenAddressing{Long,Int}Map` interface — DP-10 keeps that
  contract lean; `forEach` stays a concrete member of the Swiss classes for now.
- `SingleWriterSwissLongMap` — hand-written concurrent variant, not part of the
  mechanically-substituted matrix (a lock-free snapshot walk is a separate task).

## Verification

- `./gradlew :elastic:verifyGeneratedSwissMaps` (drift-clean after regeneration).
- `./gradlew :codegen:test` (engine + drift specs still green).
- `./gradlew :elastic:build` / `check` — compile all targets, detekt, and the
  generated + hand-written specs, including the new `forEach` coverage.
- Confirm no `%…%` residue and no >100-char line (the generator validates both).

## Follow-ups

- Phase 6: run the `iterate` column (with the rest of the matrix) on pinned
  hardware and publish the boxing-gradient numbers
  (`HashMap` boxes both · `SwissLongMap` boxes value only · `LongLongMap` boxes neither).
