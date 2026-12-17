# Codegen KDoc: never put `a`/`an` before a bracketed `%CLASS%` or `%K%`/`%V%`

The `:codegen` `TemplateEngine` runs a blunt `badArticles` check after each
substitution and rejects four literal substrings: `a [Int`, `an [Long`, and the
backtick forms of the same. Because `%CLASS%` renders to `IntIntMap` etc. and
`%K%`/`%V%` render to `Int`/`Long`, a KDoc phrase like "a [%CLASS%]" or "a `%K%`"
becomes "a [IntIntMap]" / "a `Int`" and aborts
`./gradlew :elastic:generateSwissMaps` with an "article mismatch" error naming the
template and the 1-based line.

**Why:** the guard is a plain `contains`, not a word-boundary match, so it fires on
any `Int`/`Long`-prefixed identifier, not only a bare `Int`/`Long`. The existing
templates sidestep it by writing "of [%CLASS%]" or "each `%K%`", never "a [%CLASS%]".

**How to apply:** when editing `PrimitiveMap.kt.tpl` / `SwissMap.kt.tpl` (and their
spec templates), reference a substituted type with no indefinite article in front —
"of [%CLASS%]", "yielded by [%CLASS%.forEach]", "each `%K%` key". The same
validation pass enforces ≤100-char lines and zero placeholder residue, so read a
failed generate message literally. (Found adding the non-boxing `forEach` matrix.)
