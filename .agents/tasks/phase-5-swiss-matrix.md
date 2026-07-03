# Phase 5 — The Swiss specialization matrix + boxed `MutableMap` views

**Status:** design accepted (plan approved 2026-07-03); pre-implementation review
complete — GO-WITH-CHANGES on all four lenses, all changes folded in below (§8).
Branch `phase-5`.
See the [implementation plan](elastic-hashing-implementation-plan.md) §Phase 5, the
Phase-1 [`SwissLongMap`](phase-1-swiss-long-map.md) record (DP-7 deferral), and the
Phase-4 [`SingleWriterSwissLongMap`](phase-4-swmr.md) record (§2.1 — the boxed-view
obligation discharged here).

Phase 5 makes the structures broadly usable: the DP-7 code-generation decision is
now exercised (the "3rd specialization" trigger of the Phase-1 deferral has fired),
and the DP-10 boxed view ships. Two of the five §Phase 5 deliverables are
re-scoped with rationale (§1).

---

## 1. Scope and deliverable disposition

Of the five deliverables listed in the plan's §Phase 5:

1. **More primitive specializations via codegen (DP-7)** — IN. A 2 keys × 4 values
   matrix of single-threaded Swiss-family maps (§3), produced by a template
   pipeline (§2). **DP-7b amendment:** the mechanism is a plain Gradle
   template-substitution task, *not* KSP. The duplication proved to be pure
   mechanical text substitution (`SwissLongMap` ↔ `LongLongMap` are line-for-line
   clones modulo value storage, absent protocol, interface clause, and KDoc
   placement); KSP cannot transform source text and would force re-expressing the
   audited 310-line probe algorithm as KotlinPoet builders, plus
   `kspCommonMainKotlinMetadata` wiring across 7 targets. Text templates are the
   fastutil/HPPC/Eclipse-proven approach for exactly this problem. Side effect:
   the Kotlin 2.3.x pin loses its KSP rationale (DP-7a); upgrading stays out of
   scope for this phase.
2. **Boxed `MutableMap<Long,V>` view (DP-10)** — IN (§5), for the boxed-value maps
   only: `SwissLongMap<V>`/`SwissIntMap<V>` (templated) and
   `SingleWriterSwissLongMap<V>` (hand-written, discharging the Phase-4 §2.1
   phantom-`(key → null)` obligation). Primitive-value maps get **no** views:
   boxing both sides defeats their purpose, and the `absentValue` sentinel protocol
   conflicts with `Map`'s null-based absence. Funnel/Elastic get no views this
   phase (different storage ⇒ different cursor; interop is not their niche); the
   per-class design leaves that door open at zero cost.
3. **Pluggable hashers + default finalizer + per-level salt** — ALREADY SHIPPED
   (Phases 1–3: `LongHasher` fun interface, `fmix64` default, `Fibonacci` opt-in,
   per-level salts inside funnel/elastic). This phase only adds the Int-key
   analogue `IntHasher` that the matrix needs.
4. **Optional JVM SIMD scan** — DROPPED deliberately. SWAR measured ~24% faster
   than the Vector API in the one serious Java experiment; the Vector API is still
   incubating and unreachable from common code. No `expect`/`actual` seam is added;
   SWAR remains the authoritative path everywhere. Re-open only if a future
   JDK/Vector release changes the measurement.
5. **Call-site-`equals` JVM optimization** — DEFERRED until an object-key map
   exists. It is an object-*key* optimization (direct `key.equals(other)` at the
   call site vs `Objects.equals`); every shipped map has primitive keys compared
   with `==`, so there is nothing to optimize yet.

## 2. The codegen pipeline (`:codegen`)

### 2.1 Templates and engine

Templates are readable `.kt.tpl` files — complete Kotlin source plus exactly three
engine features:

1. **Scalar placeholders** `%NAME%` (`%[A-Z_]+%`); generation fails on any
   unresolved placeholder left in output.
2. **Literal formatters** `%K(n)%` / `%V(n)%` — render a decimal as a key/value
   literal of the axis type (`42L`, `42`, `42.0`); keeps *test* templates readable.
   Signs and digit underscores pass through verbatim (`%K(-3)%`, `%V(1_000)%`) —
   specced and pinned by engine goldens.
3. **Line directives** `//#if KEY == LONG` / `//#else` / `//#end` (own line,
   stripped from output), used only for prose blocks that genuinely differ per
   key family. Unbalanced directives fail generation. There is **no value-axis
   directive**: everything value-dependent is placeholder-shaped (see the
   conversion placeholders below).

Fail-fast output invariants: no `%` residue; every line ≤ 100 chars (detekt
parity); UTF-8, `\n` endings, single trailing newline; an `a`/`an` article sanity
check. **Every text input the tool reads — templates from the classpath and
checked-in files in `check` mode — is normalized `\r\n` → `\n` on load** (review:
a CRLF working copy must not poison generation or the drift gate; see the
`.gitattributes` rule in §2.3). Output is a pure function of (templates, matrix
constants): no timestamps, paths, or locale-dependent formatting. The copyright
year is verbatim template text, so an `update-copyright` bump must touch
templates too — the drift gate (§2.3) forces exactly that, and the drift report
distinguishes header-only drift ("update the template header") from body drift
("regenerate").

**Two map templates, not one conditional template**: `SwissMap.kt.tpl`
(boxed values) and `PrimitiveMap.kt.tpl` (primitive values + `absentValue`
protocol). The families differ in ~10 structural ways (generic parameter,
interface clause + `override`s, per-member KDoc, `absentValue` ctor param, value
storage + `valueAt` cast helper, `remove` value-nulling, `isEmpty` form, …); a
single template would be mostly conditionals — unreadable and undiffable. The
probe-loop middle is duplicated across the two templates, exactly as it already is
across the two hand-written files; the drift gate and the fidelity oracle keep
both copies honest. Plus two test templates (§4) and a view-spec template (§5).

Substitution axes (excerpt): `%K%`/`%K_ARR%`/`%K_ZERO%`/`%K_MIN%`/`%K_MAX%`/
`%K_ARB%`/`%HASHER%`/`%IFACE%` per key family; `%V%`/`%V_ARR%`/`%V_ZERO%`/
`%V_ZERO_DOC%`/`%V_MIN%`/`%V_MAX%`/`%V_ARB%` per value kind; derived `%CLASS%`
(`Swiss%K%Map` / `%K%%V%Map`). Review-mandated table rules:

- **Cross-axis conversions are placeholder composition, not a fourth engine
  feature**: value-position expressions derived from a key render as
  `key.to%V%()` (and the L-shaped `.to%K%()` sites analogously) — producing
  `key.toLong()`/`key.toInt()`/`key.toDouble()`; identity conversions (e.g.
  `.toInt()` on an `Int`) are rendered as-is, valid Kotlin. This is what makes
  the cross-axis cells of the *test* templates compile (a `put(Long, Int)` call
  site cannot take a `Long` expression — Kotlin never widens implicitly) and
  their `shouldBe` expectations pass (Kotest compares boxed: `3L != 3`).
- `%V_ZERO_DOC%` is the KDoc form (`` `0` ``/`` `0.0` ``) distinct from the code
  form `%V_ZERO%` (`0L`/`0`/`0.0`) — both prose sites use the doc form.
- `%V_MIN%`/`%V_MAX%` are explicit per-kind constants, never derived textually;
  for `Double` the boundary pair is `-Double.MAX_VALUE`/`Double.MAX_VALUE`
  (`Double.MIN_VALUE` is the smallest *positive* value — the classic trap).
- `%K_ARB%`/`%V_ARB%` render `Arb.long`/`Arb.int`/`Arb.double` plus the matching
  import line.

KDoc-visible strings route through the table, including `a`/`an` article forms.
Deliberate non-substitutions: the *control* array is always a `LongArray`
regardless of key type; `Swar`, `Capacity`, `SLOT_ABSENT`, `entryCount`,
`growthLeft`, and every `hash: Long` signature stay literal (the hash pipeline is
64-bit for both key families).

KDoc conditionals (boxed template only): the "lead specialization" intro and the
concurrency-paragraph tail. `SwissIntMap` must not claim an Int single-writer
variant exists; it links `[SingleWriterSwissLongMap]` as "that derivation for
`Long` keys — no `Int`-keyed variant exists yet" (the link resolves, so the Dokka
gate stays green; what changes is the claim, not the link).

### 2.2 Generator module

New top-level module **`:codegen`** — plain `kotlin("jvm")` per the
`benchmarks-jvm` precedent, `detekt-code-analysis`, `LicenseReporter`, JUnit 5 +
Kotest tests; **no Kover** (build-time tool, not shipped code; keeps the library's
Codecov signal clean). Package `io.spine.elastic.codegen`. Sources:
`TemplateEngine`, `KeyFamily`, `ValueKind`, `MapTarget`, `SwissFamily` (the
ordered matrix), `Main` (CLI: `generate|check --module-dir …`). Templates live in
the module's resources: template edits invalidate `generateSwissMaps` through the
classpath (`processResources` → `:codegen:jar`), and golden tests load them from
it. (The *verify* task's inputs are a different matter — §2.3: it always runs.)
Module recipe details (review): `jvmToolchain(BuildSettings.javaVersion)`;
test stack = enforced `JUnit.bom` platform + Jupiter engine + Kotest assertions,
per the `kotlin-jvm-tester` conventions.

Rejected homes: `buildSrc` (config-owned — `./config/pull` overwrites it);
an included-build plugin (heavier, no repo precedent); JSON/TOML matrix config
(one consumer; Kotlin constants are type-checked and reviewed like code).

### 2.3 Wiring, drift gate, checked-in output

Generated sources are **checked into git** under the normal source roots —
reviewable API diffs, working IDE/Dokka navigation, Kover/Codecov keep measuring
the flagship maps. Each generated file carries a marker comment between the
copyright header and `package` ("GENERATED CODE — do not edit", naming the
template, axes, and the regenerate/verify commands). No annotation:
`spine-annotations` is JVM-only, unusable in `commonMain`.

In `elastic/build.gradle.kts`: a `codegenTool` resolvable configuration on
`project(":codegen")` requesting `Usage.JAVA_RUNTIME` attributes (not the legacy
default-configuration fallback); `generateSwissMaps` (`JavaExec`, manual, group
`codegen`); `verifyGeneratedSwissMaps` (`JavaExec` in `check` mode — renders each
target in memory, diffs against the checked-in file after `\r\n` normalization,
writes `build/reports/codegen/drift.txt` with first-divergence excerpts and the
remedy command, exits 1 on drift) wired into `check` — the CI gate.
`settings.gradle.kts` gains `"codegen"`. Review-mandated wiring rules:

- **The verify task always runs**: `outputs.upToDateWhen { false }`, no declared
  outputs relied upon for skipping, and it must never be marked cacheable — gate
  integrity beats saving a sub-second in-memory text compare. (The naive
  `inputs.dir` model could silently skip the gate on incremental builds.)
- **Ordering, not dependency**: nothing depends on `generateSwissMaps`; plain
  `build` never generates. But with `org.gradle.parallel=true` a single
  invocation `gradlew generateSwissMaps build` would compile stale sources while
  the generator waits on the `:codegen` jar, so every src-reading task is ordered
  after it: `KotlinCompilationTask`, `Detekt`, `DokkaGenerateTask`, `Jar`
  (sources jars), and `verifyGeneratedSwissMaps` all get
  `mustRunAfter(generateSwissMaps)`.
- **Paths**: `--module-dir` is passed absolute via `layout.projectDirectory`
  (configuration-time constant, CC-safe); the drift-report path, being
  `layout.buildDirectory`-derived, goes through `argumentProviders`.
- **Line endings**: the same PR that lands the gate appends to `.gitattributes`
  `*.kt text eol=lf`, `*.kt.tpl text eol=lf` (and `*.kts` while at it) plus a
  `git add --renormalize .` — otherwise Windows CI (`build-on-windows.yml` runs
  `build` → `check`) materializes CRLF working trees and the byte-diff gate goes
  permanently red. Read-side normalization (§2.1) covers the tool; the attribute
  covers developers' working trees.

### 2.4 Fidelity rules (the switchover)

Templates are derived by *inverse substitution* from the two hand-written files.
Acceptance for the switchover commit:

- Regenerated `SwissLongMap.kt` diff vs current = the marker block **only**.
- Regenerated `LongLongMap.kt` = marker block **plus** deletion of the now-false
  KDoc parenthetical "(That near-duplication is small enough to keep two
  hand-written maps for now; … deferred until a third specialization exists.)".
- Zero diffs below the class KDoc in either file.

**The fidelity oracle:** the four ancestral spec files (`SwissLongMapSpec`,
`SwissLongMapPropertiesSpec`, `LongLongMapSpec`, `LongLongMapPropertiesSpec`)
stay hand-written and are *permanently excluded* from generation. Both templates'
output faces them on every build, forever; the regenerated ancestral maps passing
them unchanged is the gate for everything else in this phase.

## 3. The specialization matrix

| Class             | Template     | Key  | Value  | Status      |
|-------------------|--------------|------|--------|-------------|
| `SwissLongMap<V>` | SwissMap     | Long | object | regenerated |
| `SwissIntMap<V>`  | SwissMap     | Int  | object | new         |
| `LongLongMap`     | PrimitiveMap | Long | Long   | regenerated |
| `LongIntMap`      | PrimitiveMap | Long | Int    | new         |
| `LongDoubleMap`   | PrimitiveMap | Long | Double | new         |
| `IntIntMap`       | PrimitiveMap | Int  | Int    | new         |
| `IntLongMap`      | PrimitiveMap | Int  | Long   | new         |
| `IntDoubleMap`    | PrimitiveMap | Int  | Double | new         |

Excluded from the matrix: `SingleWriterSwissLongMap` (not mechanically
substitutable — atomics change every array access, helpers sit on `Tables`, no
tombstone reuse; a second template axis for a later phase), `FunnelLongMap`,
`ElasticLongMap` (research structures, stay `Long → V`).

Hand-written Int-axis primitives:

- **`IntHasher`** — `public fun interface IntHasher { public fun hash(key: Int): Long }`;
  `Default = IntHasher { fmix64(it.toLong()) }` (reuses the public `fmix64`),
  `Fibonacci` analogous to `LongHasher.Fibonacci`. Returning `Long` keeps the
  whole hash pipeline 64-bit wide: `Swar`/`Capacity` are reused with zero changes,
  and one probe analysis covers the library. Rejected: fmix32-widened (bits 32–63
  zero would starve `Swar.groupIndex` of entropy on large tables; fmix64 is a
  bijection at the same cost class). Hand-written: a family of one, and its
  signature (`Int` in, `Long` out) breaks the symmetry a template would assume.
- **`OpenAddressingIntMap<V>`** — mirror interface; KDoc drops the "lead
  specialization" claim, cross-links `[OpenAddressingLongMap]`, and **rewords the
  concurrency-exception sentence**: no concurrent Int-keyed implementation exists
  yet; it may point at `[SingleWriterSwissLongMap]` as the Long-keyed analogue
  (link resolves). Hand-written: a family of two dominated by prose. Relatedly,
  `OpenAddressingLongMap`'s "a boxed view is a later, opt-in addition" sentence
  goes stale this phase — reworded to present tense (implementations expose
  `asMutableMap()`).

## 4. Test strategy (hybrid, frozen oracle)

- **Frozen hand-written** (never generated): the four ancestral specs (§2.4).
- **Generated (10)**: `{LongInt,LongDouble,IntInt,IntLong,IntDouble}Map{Spec,
  PropertiesSpec}` from `PrimitiveMapSpec.kt.tpl` / `PrimitiveMapPropertiesSpec.kt.tpl`
  (derived from the LongLong specs) — keeps the 13-test canon and the differential
  harness in sync across five maps and keeps Kover parity for the new classes.
  Numeric literals flow through `%K(n)%`/`%V(n)%`; the `hasher = { 0L }` worst-case
  test works verbatim for both key families because `IntHasher` also returns
  `Long`. **Cross-axis sites use conversion placeholders (§2.1)**: every
  value-position expression derived from a key — `put(key, key * %V(3)%)` shapes,
  and the expected side of every cross-axis `shouldBe` — carries `.to%V%()`
  (`.to%K%()` for the mirrored key-position sites). Review found ~12 such sites in
  `LongLongMapSpec`; without conversions, four of the five generated cells do not
  compile and the fifth hides the bug. Double nuance (corrected empirically
  during implementation — the plan's original claim was wrong): Kotest 6
  compares primitive doubles with IEEE semantics, where `NaN != NaN`, so the
  Double *value* arb excludes `NaN` (`Arb.double().filterNot { it.isNaN() }`).
  Nothing real is lost: the maps never compare values, so NaN storage is plain
  array store/load; an equality-based differential oracle is vacuous for a
  self-unequal value.
- **Hand-written new (3)**: `IntHasherSpec` (fmix64-over-widened reference values,
  Default/Fibonacci parity), `SwissIntMapSpec`, `SwissIntMapPropertiesSpec`
  (a boxed-family test template would have exactly one instantiation — the
  SwissLongMap specs being frozen — so it is pure overhead).
- **`:codegen` unit tests**: `TemplateEngineSpec` (synthetic goldens: substitution,
  formatters incl. sign/underscore pass-through and `.to%V%()` conversion rendering
  across all three value kinds, directives, CRLF-input fixtures for both read
  sites, failure modes incl. the >100-char line) and `SwissFamilySpec`
  (full-matrix in-memory render: header verbatim, marker names the right template,
  no `%` residue, double-render byte-equality, **plus the silent-corruption pins**
  — in a rendered Int-key cell assert the invariant strings survived: `hash: Long`,
  `control: LongArray`, `a [LongArray] of these words`, `entryCount.toLong()`,
  and `!= 0L` count parity; these are the sites that would compile fine if
  wrongly substituted).

detekt note: `:elastic` detekt scans only `src/commonMain` + `src/jvmMain`, so
generated *tests* are never scanned; generated *sources* are, and carry the same
inline suppressions as today.

## 5. Boxed `MutableMap` views (DP-10)

### 5.1 Iteration seam

The cursor **is** the iterator — `private inner` classes nested in each boxed-value
map (direct access to `tables` and the private `Tables`; the block is
`%K%`-substitutable template text). Cursor state: the captured table +
`(group, mask)` where `mask = Swar.matchFull(control[group])`, consumed via
`firstLane`/`clearLowest` — the pull form of the walk `rehashOrGrow` already does.
Tombstone deletion never relocates entries, so a mask stays valid across
`iterator.remove()`.

Rejected: an interface-level seam (interface members cannot be `internal`, so it
would force *public* cursor API onto every implementation); a separate-file view
(needs new `internal` seams purely to move code between files). A public
`forEach` is **out** this phase: a non-inline `(Long, V) -> Unit` boxes every key
on the JVM — the unboxed shape (a `fun interface` consumer per key type) is a
separate API decision for later.

### 5.2 View shape

`public fun asMutableMap(): MutableMap<Long, V>` — a **member** (androidx
`MutableScatterMap` precedent; an extension cannot reach the private view class),
returning a fresh stateless wrapper per call (a cached field would add a reference
word to every map instance, visible in `MemoryFootprintSpec`; wrappers over the
same map are `equals()` anyway).

Base: `kotlin.collections.AbstractMutableMap` (available in common; requires
`put` + `entries`). Overridden for O(1)/zero-alloc: `size`, `get`, `containsKey`,
`remove`, `clear`, and `containsValue` (direct control-word scan — the inherited
default allocates an entry per step). Inherited: `keys`, `values`, `putAll`,
`isEmpty`, `equals`, `hashCode`, `toString`. One documented caveat: on the JVM,
inherited `keys.remove(k)` is an iterator scan (`java.util.AbstractMap`) while
the non-JVM actual delegates to `map.remove` — identical semantics, one KDoc
sentence, no extra override classes.

Nested classes: `BoxedView` (6 fns), `BoxedEntries : AbstractMutableSet` (5 fns —
`add` throws `UnsupportedOperationException` like every JDK entry set;
conditional `remove(e)`), `EntryIterator` (4 fns), `BoxedEntry :
MutableMap.MutableEntry` (4 fns — `Map.Entry`-contract `equals`/`hashCode`/
`toString`). **`setValue` (review-corrected):** writes through by calling
`map.put(key, newValue)` — never through a captured slot index, which dangles
after a rehash triggered by a defined intervening insert — **returns that `put`'s
result** (cast `as V`; in every contract-defined call the key is still present,
so this is the true previous mapping — returning the entry's *cached* value
would violate `MutableEntry`'s "previous value corresponding to the key" when an
intervening overwrite happened), and updates the cached field so subsequent
`e.value`/`equals`/`hashCode` reflect the write. Yielded entries are
value-snapshots otherwise (KDoc sentence). Each `next()` allocates one
`BoxedEntry`; a shared reused entry is rejected — it breaks `toList()`,
collectors, anything retaining entries.

### 5.3 Modification during iteration (single-threaded family)

**modCount + fail-fast `ConcurrentModificationException`** (a common-code class),
siding with `java.util.HashMap` and Kotlin's own stdlib maps over androidx's
documented-undefined: the view's audience is exactly `java.util.Map`-idiom code,
and a stale-table iteration after a put-triggered rehash would be silent
corruption. Honest hot-path cost: one `private var modCount` plus a plain
increment on `insertAbsent`, successful `remove`, and `clear` **only** — not
`get`, not `containsKey`, not put-overwrite; the primitive API's readers never
touch it. JDK protocol: check in `next()`/`remove()` (not `hasNext`), resync
after `iterator.remove()`, `IllegalStateException` for remove-before-next and
double-remove.

### 5.4 `SingleWriterSwissLongMap` view (hand-written)

Discharges the Phase-4 §2.1 obligation:

- Snapshot iterator over `tables.load()` captured at creation; **weakly
  consistent**, no modCount, never a `ConcurrentModificationException`. Retired
  tables are frozen; on the live table, lanes only move `EMPTY → FULL → DELETED`,
  so a cached `matchFull` mask never dangles.
- **The guarantee is per-entry, not per-traversal (review-corrected — "no entry
  twice" is NOT deliverable):** each returned entry reflects a mapping that held
  at some point at or since the iterator's creation. Entries present at creation
  and not concurrently removed are traversed exactly once (a concurrent overwrite
  may surface either value); entries inserted after creation may or may not
  appear; entries removed during traversal (including by `clear()`) may still be
  returned. **A key removed and re-inserted during traversal may be traversed
  more than once — at most once per group of the captured table, possibly with
  different values — or not at all** (the re-insert lands at a later *probe*
  position, which is not a later *table* position; iteration is table-order).
  This wording goes into the KDoc verbatim, and a deterministic duplicate-yield
  pin goes into the spec (§5.5).
- **The §2.1 recheck** at the single choke point `advance()`: when the value slot
  loads `null` for a lane seen `FULL`, re-load the control word — lane no longer
  full ⇒ phantom of a racing remove, skip; still `FULL` ⇒ genuine stored null,
  emit. Requires one new helper `internal Swar.isFull(word, lane)`. The recheck
  also guards `containsValue(null)` and `entries.contains(e)` with
  `e.value == null` — the two easy-to-miss sites, pinned by tests. `view.get`/
  `containsKey` need no recheck (§2.1 proves the transient unobservable there).
- `iterator.remove()` **allowed**: it is a writer operation under the
  single-writer contract like any other view mutator (banning it protects
  nothing — the same caller can call `map.remove`). Semantics stated in KDoc:
  it removes the map's **current** mapping for the last-returned key — which may
  be a newer value than the entry yielded — and is a no-op if that key is now
  absent (including after `clear()`). The `asMutableMap()` KDoc states loudly
  that **all** view mutators are writer operations.
- **Consistency scoping (review):** only the overridden members (`size`, `get`,
  `containsKey`, `containsValue`, `remove`, `clear`, `entries.contains`) carry
  per-call guarantees. Inherited members and `java.util.Map` default methods
  reachable on the JVM (`getOrDefault`, `forEach`, `replaceAll`, `compute*`,
  `merge`) are non-atomic compositions and weakly consistent at best — e.g.
  `getOrDefault` can fabricate a `(k → null)` observation the §2.1 recheck cannot
  reach. One scoping sentence in the `asMutableMap()` KDoc covers them all.

### 5.5 View tests

- `SwissMapViewSpec.kt.tpl` → generated `SwissLongMapViewSpec` +
  `SwissIntMapViewSpec` (two instantiations justify the template). Contract canon:
  live in both directions; O(1) delegation for present/absent/null-valued keys;
  CME pins including "put-overwrite does NOT throw" (pinned deliberately);
  iterator remove + `IllegalStateException` cases; `entries.add` throws;
  `setValue` write-through **including the intervening-overwrite case (returns
  the overwritten value, not the yield-time snapshot)**; `keys`/`values`
  write-through; `view == mapOf(...)`; `asMutableMap() !== asMutableMap()` but
  equal. **Entry-contract pins (review):** yielded entry `equals`/`hashCode`
  against a foreign `Map.Entry` implementation including a null-valued entry;
  `view.hashCode() == mapOf(...).hashCode()` with a null value present;
  `entries.remove(foreignEqualEntry)` mutates, unequal foreign entry does not.
- Hand-written: `SwissLongMapViewPropertiesSpec` (differential vs `LinkedHashMap`
  *through the view*, including iterator-mutation ops; lead specialization only —
  the Int view is textually identical generated code). **Grammar constraint
  (review):** `setValue` after the entry's key was removed is contract-undefined
  territory — excluded from the differential and pinned instead by a dedicated
  deterministic test asserting whichever behavior ships (with put-write-through:
  mapping resurrected, `put` returns null, CME on the iterator's next `next()`).
  Intervening put-overwrite sequences STAY in the differential — with the §5.2
  `setValue` fix they agree with `LinkedHashMap`.
- Hand-written `SingleWriterSwissLongMapViewSpec` (snapshot pins: iteration
  completes over the old snapshot across `clear()`/rebuild with no CME;
  `iterator.remove` affects the live map; **the stale-remove pin** — yield
  `(k, v1)`, writer `remove(k)` + `put(k, v2)`, `iterator.remove()` ⇒ `k` absent;
  **the deterministic duplicate-yield pin** — constant hasher, drain group 0,
  remove + re-insert a drained key, continue ⇒ the key is yielded again from its
  later slot, pinning the documented once-per-group bound; no concurrency
  needed).
- `SingleWriterSwissLongMapStressSpec` gains two churn-iteration phases:
  (1) the map never stores null ⇒ no yielded entry may have a null value (the
  phantom-null assertion); (2) a designated-null-keys variant ⇒ any `(k, null)`
  yielded has `k` in the designated set. Invariant-only assertions — never exact
  mid-churn contents.
- **Lincheck: no additions.** View `get`/`containsKey` are pure delegation
  (re-verifying the map through one extra frame); iteration is deliberately
  weakly consistent, i.e. correctly *not* linearizable — Lincheck would report
  legal weak behaviors as violations. The stress spec is the right tool.

### 5.6 detekt ledger (review-corrected)

**Verified semantics for detekt 1.23.8 with this repo's config: `TooManyFunctions`
FIRES AT ≥ 11 — the effective per-class maximum is 10.** Getters and
nested-class functions do not count toward the enclosing class; private functions
do. (The prior "11 allowed, 12th trips" belief in
`.agents/memory/detekt-thresholds.md` is inverted and gets corrected as part of
this phase.)

Consequence: `SwissLongMap`/`SwissIntMap` at 10 + `asMutableMap()` = 11 **would
trip the gate**. Decision: a class-level `@Suppress("TooManyFunctions")` with a
one-line justifying comment in `SwissMap.kt.tpl` only. The §5.1-rejected
separate-file extraction stays rejected (this resolves its latent tension); if
LargeClass ever forces extraction anyway, the fallback files would be named
`SwissLongMapView.kt`/`SingleWriterSwissLongMapView.kt` — which the config's
existing `**/*View.kt` TooManyFunctions exclude covers.

| Class | Functions after Phase 5 | Margin (max 10) |
|---|---|---|
| `SwissLongMap` / `SwissIntMap` | 11 | suppressed, justified |
| PrimitiveMap family | 11 | suppressed, justified (`isEmpty()` is the 11th) |
| `SingleWriterSwissLongMap` | 9 | 1 |
| `Swar` (+ `isFull`) | 10 | 0 |
| `BoxedView`/`BoxedEntries`/`EntryIterator`/`BoxedEntry` | 6/5/4/4 | ample |

## 6. Benchmarks

One hand-written `IntIntMapBenchmark` (vs `HashMap<Int, Int>`, plus a
`Fibonacci`-hasher arm, following `LongLongMapBenchmark`'s structure) — the
representative extreme: narrowest keys *and* values (maximum cache-density win)
and the only new hasher. The other five new maps execute the same probe code
modulo array element width; the full matrix belongs to Phase 6's grid.
Benchmarks are never templated — they are measurement code.

## 7. Execution order and verification

1. This design record; **adversarial pre-implementation review** (four lenses:
   template fidelity, SWMR-view memory model, API/detekt surface, build wiring);
   fold GO-WITH-CHANGES results here.
2. Int-axis primitives (`IntHasher` + spec + `OpenAddressingIntMap`).
3. `:codegen` scaffold + engine tests.
4. Template derivation by inverse substitution; render-and-diff until only the
   §2.4 sanctioned deltas remain; switch over the two ancestral files.
5. **FIDELITY ORACLE GATE**: full `:elastic` suite (JVM + host Native), four
   frozen specs untouched, detekt, `dokkaGenerate` — all green before anything
   below. A failure means the template is wrong, never the tests.
6. Matrix expansion (6 new sources) + hand-written SwissIntMap specs; full run.
7. Test templates + 10 generated test files; full run.
8. Views: boxed template evolves (modCount + `asMutableMap()` + nested classes;
   a normal reviewed diff of checked-in generated output); `Swar.isFull`
   (+ `SwarSpec` case); hand-written SWMR view; view specs + stress extensions;
   `OpenAddressingLongMap` KDoc touch-up.
9. Task wiring (incl. the `.gitattributes` LF rule + renormalize, §2.3) +
   **order-sensitive drift-gate mutation test**: run `check` green FIRST, then
   corrupt a generated file, re-run `check` *without* `clean` or `--rerun-tasks`,
   expect a readable failure, restore — the order guards against up-to-date-skip
   wiring regressions. Also verify `gradlew generateSwissMaps build` schedules
   generation before compilation (the `mustRunAfter` net).
10. `IntIntMapBenchmark` + smoke run.
11. Docs + PR mechanics: DP-7b/DP-10 entries in the decisions log; README refresh
    (stale phase list, missing `benchmarks-jvm`); `docs/project.md` status;
    `docs/performance-goals.md` Phase-5 block; **correct
    `.agents/memory/detekt-thresholds.md`** (§5.6); full `./gradlew build`;
    dependency reports committed separately; version bump at PR time; `/pre-pr`
    with the post-implementation review panel (`kotlin-engineer`,
    `spine-code-review`, `review-docs`, `dependency-audit`).

## 8. Review outcome — GO-WITH-CHANGES (all folded in above)

Four adversarial lenses (template fidelity, SWMR-view memory model, API/detekt
surface, build wiring), each finding independently verified by a refute-first
pass: **8 majors confirmed, 0 refuted, 12 minors — all adopted.**

Confirmed majors and where they landed:

1. *Cross-axis test-template cells don't compile as designed* (4 of 5 generated
   Spec cells; Kotlin never widens, Kotest compares boxed) → conversion
   placeholders `.to%K%()`/`.to%V%()` as ordinary substitution, no fourth engine
   feature; the "value-kind conditional" sentence deleted (§2.1, §4).
2. + 6. *CRLF breaks the drift gate on Windows CI* (no `.kt` rule in
   `.gitattributes`; `build-on-windows.yml` runs `check`) → read-side `\r\n`
   normalization at both tool read sites + `.gitattributes` LF rules +
   renormalize in the gate-landing change (§2.1, §2.3).
3. *SWMR "no entry twice" undeliverable* — remove + re-insert lands at a later
   probe position, not a later table position; a key may be yielded once per
   group of the captured table, or zero times → per-entry weak-consistency
   wording + deterministic duplicate-yield pin (§5.4, §5.5).
4. *detekt `TooManyFunctions` fires at ≥ 11, not > 11* — `SwissLongMap` +
   `asMutableMap()` would trip → template-level justified suppression; ledger
   table; memory-file correction (§5.6).
5. *`setValue` returning the cached previous violates the `MutableEntry`
   contract* under intervening overwrite → return `map.put(...)`'s result,
   write-through by key never by slot index (§5.2).
7. *Verify task could be silently skipped by up-to-date checks* →
   `outputs.upToDateWhen { false }`, never cacheable, order-sensitive mutation
   test (§2.3, §7 step 9).
8. *Stale-compile race for `generateSwissMaps build` under parallel execution*
   → `mustRunAfter` net over compile/detekt/Dokka/Jar/verify (§2.3).

Minors adopted (highlights): `%V_MIN%` as explicit constants with the
`-Double.MAX_VALUE` trap documented, `%V_ZERO_DOC%`, `%K_ARB%` + import
placeholder, formatter sign/underscore spec, silent-corruption string pins in
`SwissFamilySpec`, header-only vs body drift distinction, consistency-scoping
KDoc for JVM `Map` default methods, `iterator.remove` current-mapping semantics
+ stale-remove pin, entry-contract pins (foreign-entry equality, null-valued
`hashCode` parity), `codegenTool` with `Usage.JAVA_RUNTIME`, `:codegen` recipe
completion (toolchain + JUnit BOM + Kotest), absolute `--module-dir` +
`argumentProviders` for the report path, `OpenAddressingIntMap` concurrency
sentence + `OpenAddressingLongMap` present-tense reword.

## 9. What shipped — verification results

Everything in §1–§6, with these execution notes and deviations:

- **`:codegen`** (new module): `TemplateEngine` (3-feature grammar + fail-fast
  invariants incl. CRLF normalization on every read, the `a`/`an` article check —
  which caught a real `"a `Int`"` bug in `LongIntMap`'s KDoc on its first run —
  and the ≤ 100-char line check, which forced the 5-line GENERATED marker
  format), `KeyFamily`/`ValueKind` (single-parameter enums, everything derived
  from `typeName`), `MapTarget`, `SwissFamily` (20 targets), `Main`
  (`generate`/`check`). 14 engine unit tests; detekt clean.
- **Templates** (module resources): `SwissMap.kt.tpl`, `PrimitiveMap.kt.tpl`
  (derived by scripted inverse substitution with per-site occurrence-count
  assertions), `PrimitiveMapSpec.kt.tpl`, `PrimitiveMapPropertiesSpec.kt.tpl`,
  `SwissMapViewSpec.kt.tpl`.
- **Fidelity oracle gate: PASSED.** Switchover diffs were exactly the §2.4
  sanctioned deltas (verified via `git diff`); the four frozen ancestral specs
  pass unchanged against the regenerated maps on JVM + macosArm64; detekt,
  Dokka, and the drift gate green.
- **20 generated files checked in**: 8 map sources + 10 primitive-cell specs +
  2 boxed-view specs. Hand-written: `IntHasher` (+spec), `OpenAddressingIntMap`,
  `SwissIntMapSpec`/`PropertiesSpec` (13 + 2 tests), `Swar.isFull` (+spec case),
  `SwissLongMapViewPropertiesSpec`, `SingleWriterSwissLongMapViewSpec`
  (18 tests incl. both §5.5 pins), two new `StressSpec` churn-iteration phases.
- **SWMR view mutation experiment (the harness has teeth):** disabling the
  §5.4 `advance()` recheck fails both new stress phases within seconds;
  restored and re-verified. Same for the drift gate: an order-sensitive
  mutation test (green `check` → hand-edit a generated file → incremental
  re-run) failed with the exact line, expected/actual pair, and remedy command;
  `generateSwissMaps build` in one invocation schedules generation before
  compilation (the `mustRunAfter` net, checked via `--dry-run`).
- **Deviations from the plan as reviewed:**
  1. The Kotest/NaN claim in §4 was wrong and is corrected there: the `Double`
     value arb excludes `NaN` (IEEE semantics in Kotest 6), losing nothing (the
     maps never compare values).
  2. Execution order: the 6 new map sources landed together with the ancestral
     switchover (steps 4+6 of §7 in one `generate` run) — harmless, since the
     frozen specs still isolate ancestral fidelity and the new maps were
     compile-only until their specs landed.
  3. The §5.5 setValue-after-removal pin runs on `SwissLongMap<Int?>` rather
     than `<Int>`: with a non-null `V`, observing the `null` "previous" that
     write-through `put` returns in the contract-undefined regime crashes
     Kotlin/Native (null unboxed at a concretely-typed call site). The nullable
     pin exercises the identical code path; the test KDoc records the
     rationale.
  4. `SingleWriterSwissLongMap`'s consistency-scoping KDoc lists `put` among
     the per-call-guarantee members (§5.4's list omitted it; the claim is
     accurate — `put` is an overridden delegating member).
- **Gradle wiring** landed as §2.3 (incl. `Usage.JAVA_RUNTIME` attributes,
  `argumentProviders` for the report path, `outputs.upToDateWhen { false }`,
  the `mustRunAfter` net, and the `.gitattributes` LF rules).
- **Benchmark (smoke, 1 fork/1 iteration, this host — indicative only):**
  `IntIntMap` vs boxed `HashMap<Int, Int>` at 1M entries: random-access lookup
  ~2.3× faster, pre-sized insert ~1.8× faster; in-cache lookup ~1.4×, insert ≈
  parity; `IntHasher.Fibonacci` ~1.4× faster than the default in-cache.
  Recorded in `docs/performance-goals.md` §Phase 5.
- **detekt ledger confirmed** (§5.6): boxed maps at 11 with the justified
  template-level suppression; `SingleWriterSwissLongMap` class body ~547 lines
  (LargeClass headroom ~53); no extraction fallback needed.
- **Docs:** README phase list + modules refreshed; `docs/project.md` status +
  Kotlin-pin note updated; `docs/performance-goals.md` §Phase 5 added; DP-7b
  recorded in the decisions log; `.agents/memory/detekt-thresholds.md`
  corrected (fires at ≥ 11 ⇒ effective max 10).
- **Post-implementation review panel** (`kotlin-engineer` APPROVE,
  `spine-code-review` APPROVE WITH CHANGES, `review-docs` APPROVE WITH
  CHANGES): **zero must-fix across all three**; every should-fix and nit
  applied — SWMR view `entries` stored once; codegen enums refactored to
  exhaustive `when (this)` (as computed `get()` properties, NOT initializers —
  the reviewer's literal suggestion of `when (this)` in enum-entry
  *initializers* is an init-order trap: the `WhenMappings` class references
  sibling entries that do not exist yet during construction); CLI malformed
  options route to usage; `DriftCheckSpec` (6 tests over the drift-report
  failure paths); `@DisplayName` on the plain-JVM codegen suites; build-script
  string constants + imports hoisted; `Swar.isFull` parenthesized; O-notation/
  `modCount` backticks (via the template); Markdown staleness and reflow fixes.
- **`isEmpty` unified to a function (owner decision):** the primitive-value
  family's `val isEmpty` was converted to `fun isEmpty()` so the whole Swiss
  family (interface-bearing and primitive alike) exposes the same shape. The
  change landed in `PrimitiveMap.kt.tpl` + `PrimitiveMapSpec.kt.tpl`, was
  hand-applied to the frozen `LongLongMapSpec` oracle (a deliberate edit to a
  hand-written file — the oracle stays non-generated), and pushed the primitive
  family to 11 functions, so it gained the same justified
  `@Suppress("TooManyFunctions")` the boxed maps carry. Green on JVM + Native.
