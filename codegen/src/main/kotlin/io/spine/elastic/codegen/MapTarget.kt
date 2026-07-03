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
 * One generated file: a template, the axes to render it for, and where the
 * output lives inside the `:elastic` module.
 *
 * @property template the template resource name, e.g. `PrimitiveMap.kt.tpl`
 * @property outputPath the output file path relative to the `:elastic` module
 *           directory, always with `/` separators
 * @property key the key family of this instantiation
 * @property value the value kind, or `null` for the boxed-value family
 * @property className the simple name of the generated class, e.g. `LongIntMap`
 */
internal class MapTarget(
    val template: String,
    val outputPath: String,
    val key: KeyFamily,
    val value: ValueKind?,
    val className: String,
) {

    /** The human-readable axes note for the GENERATED marker comment. */
    private val axes: String =
        if (value == null) {
            "`${key.typeName}` keys → object values"
        } else {
            "`${key.typeName}` keys → `${value.typeName}` values"
        }

    /** Builds the full substitution context for this target. */
    fun context(): RenderContext {
        val scalars = buildMap {
            put("CLASS", className)
            put("SWISS", "Swiss${key.typeName}Map")
            put("TEMPLATE", template)
            put("AXES", axes)
            put("K", key.typeName)
            put("K_ARR", key.arrayType)
            put("K_ARR_A", key.arrayWithArticle)
            put("K_ZERO", key.zero)
            put("K_MIN", key.min)
            put("K_MAX", key.max)
            put("K_ARB", key.arb)
            put("HASHER", key.hasher)
            put("IFACE", key.mapInterface)
            if (value != null) {
                put("V", value.typeName)
                put("V_A", value.withArticle)
                put("V_ARR", value.arrayType)
                put("V_ARR_A", value.arrayWithArticle)
                put("V_ZERO", value.zero)
                put("V_ZERO_DOC", value.zeroDoc)
                put("V_MIN", value.min)
                put("V_MAX", value.max)
                put("V_ARB", value.arb)
                put("V_ARB_EXPR", value.arbExpression)
            }
            put("ARB_IMPORTS", arbImports())
        }
        val conditions = buildMap {
            put("KEY", key.name)
            if (value != null) {
                put("VALUE", value.name)
            }
        }
        val literals = buildMap<String, (String) -> String> {
            put("K", key::literal)
            if (value != null) {
                put("V", value::literal)
            }
        }
        return RenderContext(scalars, conditions, literals)
    }

    /**
     * The deduplicated, sorted import block for the kotest-property `Arb`
     * factories both axes need — one scalar, so an `Int → Int` cell never
     * renders the same import twice.
     */
    private fun arbImports(): String {
        val imports = buildSet {
            add(key.arbImport)
            value?.let { addAll(it.arbImports) }
        }
        return imports.sorted().joinToString("\n")
    }
}
