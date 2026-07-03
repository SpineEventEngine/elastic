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

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import kotlin.test.Test
import org.junit.jupiter.api.DisplayName

@DisplayName("`TemplateEngine` should")
internal class TemplateEngineSpec {

    private fun context(
        scalars: Map<String, String> = emptyMap(),
        conditions: Map<String, String> = emptyMap(),
        literals: Map<String, (String) -> String> = emptyMap(),
    ) = RenderContext(scalars, conditions, literals)

    private val intIntContext = context(
        scalars = mapOf("K" to "Int", "V" to "Int"),
        conditions = mapOf("KEY" to "INT", "VALUE" to "INT"),
        literals = mapOf(
            "K" to KeyFamily.INT::literal,
            "V" to ValueKind.INT::literal,
        ),
    )

    private val longDoubleContext = context(
        scalars = mapOf("K" to "Long", "V" to "Double"),
        conditions = mapOf("KEY" to "LONG", "VALUE" to "DOUBLE"),
        literals = mapOf(
            "K" to KeyFamily.LONG::literal,
            "V" to ValueKind.DOUBLE::literal,
        ),
    )

    @Test
    fun `substitutes scalar placeholders`() {
        val out = TemplateEngine.render("t", "val x: %K% = f(%V%)\n", longDoubleContext)
        out shouldBe "val x: Long = f(Double)\n"
    }

    @Test
    fun `composes conversion calls from scalar placeholders`() {
        // The review-mandated cross-axis idiom: `key.to%V%()`.
        TemplateEngine.render("t", "put(key, key.to%V%())\n", longDoubleContext)
            .shouldBe("put(key, key.toDouble())\n")
        TemplateEngine.render("t", "put(key, key.to%V%())\n", intIntContext)
            .shouldBe("put(key, key.toInt())\n")
    }

    @Test
    fun `renders literals per axis for all value kinds`() {
        val longLong = context(
            literals = mapOf("K" to KeyFamily.LONG::literal, "V" to ValueKind.LONG::literal),
        )
        TemplateEngine.render("t", "%K(42)% %V(7)%\n", longLong) shouldBe "42L 7L\n"
        TemplateEngine.render("t", "%K(42)% %V(7)%\n", intIntContext) shouldBe "42 7\n"
        TemplateEngine.render("t", "%K(42)% %V(7)%\n", longDoubleContext) shouldBe "42L 7.0\n"
    }

    @Test
    fun `passes signs and digit underscores through literals`() {
        TemplateEngine.render("t", "%K(-3)% %V(1_000)%\n", longDoubleContext)
            .shouldBe("-3L 1_000.0\n")
    }

    @Test
    fun `selects the matching directive branch and strips directive lines`() {
        val template = """
            //#if KEY == LONG
            long prose
            //#else
            int prose
            //#end
            shared
        """.trimIndent() + "\n"
        TemplateEngine.render("t", template, longDoubleContext) shouldBe "long prose\nshared\n"
        TemplateEngine.render("t", template, intIntContext) shouldBe "int prose\nshared\n"
    }

    @Test
    fun `normalizes CRLF template input to LF output`() {
        val out = TemplateEngine.render("t", "a\r\nb: %K%\r\n", intIntContext)
        out shouldBe "a\nb: Int\n"
    }

    @Test
    fun `fails on an unresolved placeholder, naming the line`() {
        val error = shouldThrow<IllegalStateException> {
            TemplateEngine.render("t", "fine\n%NOPE%\n", intIntContext)
        }
        error.message shouldContain "t:2"
        error.message shouldContain "%NOPE%"
    }

    @Test
    fun `fails on a literal for a missing axis`() {
        val noValue = context(literals = mapOf("K" to KeyFamily.LONG::literal))
        shouldThrow<IllegalStateException> {
            TemplateEngine.render("t", "%V(1)%\n", noValue)
        }.message shouldContain "%V(n)%"
    }

    @Test
    fun `fails on nested, unbalanced, and orphaned directives`() {
        shouldThrow<IllegalStateException> {
            TemplateEngine.render(
                "t",
                "//#if KEY == LONG\n//#if VALUE == INT\n//#end\n//#end\n",
                intIntContext,
            )
        }.message shouldContain "nested"
        shouldThrow<IllegalStateException> {
            TemplateEngine.render("t", "//#if KEY == LONG\nx\n", intIntContext)
        }.message shouldContain "missing `//#end`"
        shouldThrow<IllegalStateException> {
            TemplateEngine.render("t", "//#else\n", intIntContext)
        }.message shouldContain "//#else"
        shouldThrow<IllegalStateException> {
            TemplateEngine.render("t", "//#if COLOR == RED\n//#end\n", intIntContext)
        }.message shouldContain "unknown condition axis"
    }

    @Test
    fun `fails when a line exceeds the length ceiling after substitution`() {
        val wide = context(scalars = mapOf("W" to "x".repeat(99)))
        shouldThrow<IllegalStateException> {
            TemplateEngine.render("t", "yy%W%\n", wide)
        }.message shouldContain "exceeds"
    }

    @Test
    fun `fails on article mismatches around substituted type names`() {
        val bad = context(scalars = mapOf("K_ARR" to "IntArray"))
        shouldThrow<IllegalStateException> {
            TemplateEngine.render("t", "keys live in a `%K_ARR%`\n", bad)
        }.message shouldContain "article"
    }

    @Test
    fun `fails without exactly one trailing newline`() {
        shouldThrow<IllegalStateException> {
            TemplateEngine.render("t", "no newline", intIntContext)
        }.message shouldContain "trailing newline"
        shouldThrow<IllegalStateException> {
            TemplateEngine.render("t", "two\n\n", intIntContext)
        }.message shouldContain "trailing newline"
    }

    @Test
    fun `fails on residue introduced by a replacement`() {
        val sneaky = context(scalars = mapOf("A" to "%B%", "B" to "x"))
        shouldThrow<IllegalStateException> {
            TemplateEngine.render("t", "%A%\n", sneaky)
        }.message shouldContain "residue"
    }

    @Test
    fun `renders multi-line scalar replacements`() {
        val imports = context(
            scalars = mapOf(
                "ARB_IMPORTS" to "import a.b\nimport c.d",
            ),
        )
        TemplateEngine.render("t", "%ARB_IMPORTS%\n", imports)
            .shouldBe("import a.b\nimport c.d\n")
    }
}
