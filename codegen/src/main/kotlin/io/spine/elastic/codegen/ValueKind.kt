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
 * The primitive-value axis of the specialization matrix.
 *
 * Applies to the `PrimitiveMap` template family only; the boxed-value family
 * stores object values and has no value axis.
 */
internal enum class ValueKind(val typeName: String) {

    LONG("Long"),
    INT("Int"),
    DOUBLE("Double");

    /** The primitive-array type holding the values. */
    val arrayType: String = "${typeName}Array"

    /**
     * The zero literal of the value type.
     *
     * The branchy members are computed properties dispatching exhaustively on
     * the entry — never `else`-defaulted string comparison, so a new kind fails
     * to compile until every member decides for it — and never entry-referencing
     * initializers, which would run before the sibling entries exist.
     */
    val zero: String
        get() = when (this) {
            LONG -> "0L"
            INT -> "0"
            DOUBLE -> "0.0"
        }

    /** The zero as KDoc prose. */
    val zeroDoc: String
        get() = when (this) {
            LONG, INT -> "`0`"
            DOUBLE -> "`0.0`"
        }

    /**
     * The smallest value, spelled as source text.
     *
     * For `Double` this is the negated maximum: `Double.MIN_VALUE` is the
     * smallest *positive* double — the classic boundary trap.
     */
    val min: String
        get() = when (this) {
            LONG, INT -> "$typeName.MIN_VALUE"
            DOUBLE -> "-Double.MAX_VALUE"
        }

    /** The largest value, spelled as source text. */
    val max: String = "$typeName.MAX_VALUE"

    /** The kotest-property `Arb` factory for values. */
    val arb: String = "Arb.${typeName.lowercase()}"

    /** The import line behind [arb]. */
    val arbImport: String = "import io.kotest.property.arbitrary.${typeName.lowercase()}"

    /**
     * A complete value-generator expression.
     *
     * For `Double` it excludes `NaN`: Kotest compares primitive doubles with
     * IEEE semantics, where `NaN != NaN`, so an equality-based differential
     * oracle cannot assert anything about it — and the maps never compare
     * values, so nothing real is lost.
     */
    val arbExpression: String
        get() = when (this) {
            LONG, INT -> "$arb()"
            DOUBLE -> "Arb.double().filterNot { it.isNaN() }"
        }

    /** The import lines behind [arbExpression]. */
    val arbImports: List<String>
        get() = when (this) {
            LONG, INT -> listOf(arbImport)
            DOUBLE -> listOf(arbImport, "import io.kotest.property.arbitrary.filterNot")
        }

    /** The array-type mention with its article, for KDoc prose. */
    val arrayWithArticle: String
        get() = when (this) {
            LONG, DOUBLE -> "a `$arrayType`"
            INT -> "an `$arrayType`"
        }

    /** The bare value-type mention with its article, for KDoc prose. */
    val withArticle: String
        get() = when (this) {
            LONG, DOUBLE -> "a `$typeName`"
            INT -> "an `$typeName`"
        }

    /** Renders [digits] as a value literal of this kind. */
    fun literal(digits: String): String = when (this) {
        LONG -> "${digits}L"
        INT -> digits
        DOUBLE -> "$digits.0"
    }
}
