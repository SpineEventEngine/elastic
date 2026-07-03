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
 * The key-type axis of the specialization matrix.
 *
 * A family carries every key-dependent string a template can mention. The hash
 * pipeline stays 64-bit for both families (`IntHasher` also returns `Long`), so
 * nothing here touches hashing internals.
 */
internal enum class KeyFamily(val typeName: String) {

    LONG("Long"),
    INT("Int");

    /** The primitive-array type holding the keys. */
    val arrayType: String = "${typeName}Array"

    /**
     * The zero literal of the key type.
     *
     * A computed property dispatching exhaustively on the entry (see the note
     * in [ValueKind.zero] on why not an `else`-defaulted comparison and not an
     * entry-referencing initializer).
     */
    val zero: String
        get() = when (this) {
            LONG -> "0L"
            INT -> "0"
        }

    /** The smallest key value, spelled as source text. */
    val min: String = "$typeName.MIN_VALUE"

    /** The largest key value, spelled as source text. */
    val max: String = "$typeName.MAX_VALUE"

    /** The hasher interface of this family. */
    val hasher: String = "${typeName}Hasher"

    /** The open-addressing map interface of this family. */
    val mapInterface: String = "OpenAddressing${typeName}Map"

    /** The kotest-property `Arb` factory for keys. */
    val arb: String = "Arb.${typeName.lowercase()}"

    /** The import line behind [arb]. */
    val arbImport: String = "import io.kotest.property.arbitrary.${typeName.lowercase()}"

    /** The array-type mention with its article, for KDoc prose. */
    val arrayWithArticle: String
        get() = when (this) {
            LONG -> "a `$arrayType`"
            INT -> "an `$arrayType`"
        }

    /** Renders [digits] as a key literal of this family. */
    fun literal(digits: String): String = when (this) {
        LONG -> "${digits}L"
        INT -> digits
    }
}
