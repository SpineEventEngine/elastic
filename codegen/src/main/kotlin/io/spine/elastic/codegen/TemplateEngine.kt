/*
 * Copyright 2026, TeamDev. All rights reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Redistribution and use in source and/or binary forms, with or without
 * modification, must retain the above copyright notice and the following
 * disclaimer.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
 * "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT
 * LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
 * A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT
 * OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
 * SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT
 * LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
 * DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY
 * THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
 * (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
 * OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */

package io.spine.elastic.codegen

/**
 * Renders a `.kt.tpl` template into Kotlin source text by deterministic
 * substitution.
 *
 * The template grammar has exactly three features:
 *
 * 1. Scalar placeholders `%NAME%` (`%[A-Z_]+%`), resolved from
 *    [RenderContext.scalars]. An unresolved placeholder fails the render.
 * 2. Literal formatters `%K(n)%` / `%V(n)%`, rendering a decimal as a key or
 *    value literal of the target's axis type (`42L`, `42`, `42.0`). Signs and
 *    digit underscores pass through verbatim (`%K(-3)%`, `%V(1_000)%`).
 * 3. Line directives `//#if AXIS == VALUE` / `//#else` / `//#end`, each on its
 *    own line and stripped from the output, selecting prose blocks per
 *    [RenderContext.conditions]. Nesting is not supported and fails the render.
 *
 * Every failure names the template and the 1-based line. Output invariants are
 * enforced after substitution: no placeholder residue, no line over
 * [MAX_LINE_LENGTH] characters, exactly one trailing newline, and no `a`/`an`
 * article mismatch in front of substituted type names. All input is
 * [normalized][normalize] to `\n` line endings first, so a CRLF working copy
 * cannot poison the output.
 */
internal object TemplateEngine {

    /** The line-length ceiling shared with the detekt configuration. */
    internal const val MAX_LINE_LENGTH = 100

    private val scalar = Regex("%([A-Z_]+)%")
    private val literal = Regex("""%([KV])\((-?\d[\d_]*)\)%""")
    private val ifDirective = Regex("""^\s*//#if ([A-Z]+) == ([A-Z]+)\s*$""")
    private val elseDirective = Regex("""^\s*//#else\s*$""")
    private val endDirective = Regex("""^\s*//#end\s*$""")

    /** Substrings that betray a wrong `a`/`an` article after substitution. */
    private val badArticles = listOf("a `Int", "an `Long", "a [Int", "an [Long")

    /** Normalizes line endings; applied to every text this tool reads. */
    fun normalize(text: String): String = text.replace("\r\n", "\n")

    /**
     * Renders [template] (named [name] in diagnostics) for [context] and
     * returns the finished source text.
     */
    fun render(name: String, template: String, context: RenderContext): String {
        val lines = normalize(template).split("\n")
        val selected = select(name, lines, context)
        val substituted = selected.mapIndexed { index, line ->
            substituteLine("$name:${index + 1}", line, context)
        }
        // Re-split before validation: a scalar replacement may span lines.
        val text = substituted.joinToString("\n")
        validate(name, text.split("\n"))
        return text
    }

    /** Applies the line directives, returning the selected lines only. */
    private fun select(name: String, lines: List<String>, context: RenderContext): List<String> {
        val out = ArrayList<String>(lines.size)
        var active: Boolean? = null
        var sawElse = false
        lines.forEachIndexed { index, line ->
            val at = "$name:${index + 1}"
            val opened = ifDirective.matchEntire(line)
            when {
                opened != null -> {
                    check(active == null) { "$at: nested `//#if` is not supported." }
                    val axis = opened.groupValues[1]
                    val actual = context.conditions[axis]
                        ?: error("$at: unknown condition axis `$axis`.")
                    active = actual == opened.groupValues[2]
                    sawElse = false
                }
                elseDirective.matches(line) -> {
                    val open = active
                    check(open != null && !sawElse) { "$at: `//#else` without an open `//#if`." }
                    active = !open
                    sawElse = true
                }
                endDirective.matches(line) -> {
                    check(active != null) { "$at: `//#end` without an open `//#if`." }
                    active = null
                }
                else -> if (active != false) {
                    out.add(line)
                }
            }
        }
        check(active == null) { "$name: unbalanced `//#if` — missing `//#end`." }
        return out
    }

    /** Resolves literal formatters, then scalar placeholders, on one line. */
    private fun substituteLine(at: String, line: String, context: RenderContext): String {
        val withLiterals = literal.replace(line) { match ->
            val axis = match.groupValues[1]
            val render = context.literals[axis]
                ?: error("$at: this target renders no `%$axis(n)%` literals.")
            render(match.groupValues[2])
        }
        return scalar.replace(withLiterals) { match ->
            val key = match.groupValues[1]
            context.scalars[key] ?: error("$at: unresolved placeholder `%$key%`.")
        }
    }

    /** Enforces the output invariants; fails with the first offending line. */
    private fun validate(name: String, lines: List<String>) {
        lines.forEachIndexed { index, line ->
            val at = "$name:${index + 1}"
            check(!scalar.containsMatchIn(line) && !literal.containsMatchIn(line)) {
                "$at: placeholder residue in `$line`."
            }
            check(line.length <= MAX_LINE_LENGTH) {
                "$at: line exceeds $MAX_LINE_LENGTH characters after substitution."
            }
            badArticles.forEach { bad ->
                check(!line.contains(bad)) { "$at: article mismatch — found `$bad`." }
            }
        }
        val endsWithOne = lines.size > 1 &&
            lines.last().isEmpty() &&
            lines[lines.size - 2].isNotEmpty()
        check(endsWithOne) { "$name: output must end with exactly one trailing newline." }
    }
}
