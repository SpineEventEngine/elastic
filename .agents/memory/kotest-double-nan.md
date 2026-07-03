# Kotest compares primitive `Double`s with IEEE semantics (`NaN != NaN`)

Kotest 6 `shouldBe` on same-type `Double` values fails on `NaN shouldBe NaN`
("expected:<NaN> but was:<NaN>") — it does NOT use boxed `equals`, under which
`NaN == NaN` would hold.

**Why:** differential/property tests that pipe `Arb.double()` values through an
equality assertion break the moment `NaN` is generated, even when the code
under test is value-agnostic (pure storage).

**How to apply:** exclude `NaN` from value generators when the assertion is
equality-based and the subject never compares values
(`Arb.double().filterNot { it.isNaN() }`) — nothing real is lost; `-0.0` needs
no special handling (both sides store and return the same value). See the
`PrimitiveMapPropertiesSpec.kt.tpl` template and `ValueKind.arbExpression`
(Phase 5, found when the generated `Double`-cell specs first ran).
