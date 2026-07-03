---
name: detekt-thresholds
description: Effective detekt limits to design production Kotlin around in this repo (TooManyFunctions fires AT 11 so max is 10, LongMethod 60, complexity 15, ReturnCount 2)
metadata:
  type: reference
---
detekt runs from the config-distributed `buildSrc/quality/detekt-config.yml`, which
overrides only a few rules (`MagicNumber` ignores -1/0/1/2/3; `MaxLineLength` 100; test
files excused from `LongMethod` / `TooManyFunctions` / ticked-name naming). Everything
else uses detekt defaults, so the effective limits for production Kotlin are:

- `TooManyFunctions`: fires at **`>=` threshold 11**, so the effective maximum is
  **10 functions per class** (verified empirically against detekt 1.23.8 with this
  config during Phase 5 — the earlier "11 allowed, a 12th trips it" note here was
  inverted). Nested classes count separately; property getters are not counted;
  private functions are. Post-Phase-5 margins: the Swiss boxed maps and the
  primitive-map family both carry a justified class-level suppression at 11
  (`asMutableMap` / `isEmpty()` respectively is the 11th); `Swar` sits at exactly
  10 — the next added function faces the gate.
- `LongMethod`: 60 lines.
- `CyclomaticComplexMethod`: complexity 15.
- `ReturnCount`: 2 returns per function.
- `NestedBlockDepth`: 4.
- `LoopWithTooManyJumpStatements`: 1 break/continue/return per loop.

Suppress with a one-line justifying comment where the algorithm genuinely needs it (as
the open-addressing maps in `io.spine.elastic` do), or refactor to fit. The `benchmarks`
module has no `detekt` task.
