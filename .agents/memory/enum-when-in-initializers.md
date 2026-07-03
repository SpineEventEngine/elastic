# `when (this)` in enum-entry initializers is an init-order trap

`when (this)` over enum entries inside a **property initializer** of the same
enum compiles to a `WhenMappings` lookup that references sibling entries — which
do not exist yet while the first entry is still constructing, so the class
initializer can crash (`ExceptionInInitializerError`).

**Why:** enum entries are constructed one by one during the enum's own class
init; `WhenMappings`' static init calls `values()`/entry refs re-entrantly.

**How to apply:** when a per-entry value needs exhaustive dispatch, make it a
*computed* property (`val x get() = when (this) { … }`) or a function — both
run after construction, keep exhaustiveness (no `else`), and stay compile-safe
when a new entry is added. Plain derivations without branching can stay as
initializers. See `codegen`'s `ValueKind`/`KeyFamily` for the pattern
(Phase 5; a reviewer suggested the initializer form and it was corrected to
computed properties).
