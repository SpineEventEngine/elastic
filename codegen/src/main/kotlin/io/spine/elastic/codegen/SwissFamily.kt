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
 * The ordered matrix of every generated file in the Swiss single-threaded
 * family: 2 key families × (object values + 3 primitive value kinds).
 *
 * `SingleWriterSwissLongMap`, `FunnelLongMap`, and `ElasticLongMap` are
 * deliberately absent — the concurrent variant is not mechanically
 * substitutable, and the paper structures stay `Long → V`.
 */
internal object SwissFamily {

    private const val MAIN = "src/commonMain/kotlin/io/spine/elastic"
    private const val TEST = "src/commonTest/kotlin/io/spine/elastic"

    /**
     * The primitive-value cells whose specs are generated: every cell except
     * `Long → Long`, whose hand-written specs are the frozen fidelity oracle
     * of the pipeline and must never become generator output.
     */
    private val freshPrimitiveCells = listOf(
        KeyFamily.LONG to ValueKind.INT,
        KeyFamily.LONG to ValueKind.DOUBLE,
        KeyFamily.INT to ValueKind.INT,
        KeyFamily.INT to ValueKind.LONG,
        KeyFamily.INT to ValueKind.DOUBLE,
    )

    /** The generated production sources. */
    val production: List<MapTarget> = listOf(
        boxed(KeyFamily.LONG),
        boxed(KeyFamily.INT),
        primitive(KeyFamily.LONG, ValueKind.LONG),
    ) + freshPrimitiveCells.map { (key, value) -> primitive(key, value) }

    /**
     * The generated test sources: specs for the fresh primitive cells, plus the
     * boxed-view contract specs for both boxed cells.
     */
    val tests: List<MapTarget> = freshPrimitiveCells.flatMap { (key, value) ->
        listOf(
            spec("PrimitiveMapSpec.kt.tpl", "Spec", key, value),
            spec("PrimitiveMapPropertiesSpec.kt.tpl", "PropertiesSpec", key, value),
        )
    } + listOf(
        viewSpec(KeyFamily.LONG),
        viewSpec(KeyFamily.INT),
    )

    /** Every generated file, in a stable order. */
    val targets: List<MapTarget> = production + tests

    private fun boxed(key: KeyFamily): MapTarget {
        val name = "Swiss${key.typeName}Map"
        return MapTarget(
            template = "SwissMap.kt.tpl",
            outputPath = "$MAIN/$name.kt",
            key = key,
            value = null,
            className = name,
        )
    }

    private fun primitive(key: KeyFamily, value: ValueKind): MapTarget {
        val name = "${key.typeName}${value.typeName}Map"
        return MapTarget(
            template = "PrimitiveMap.kt.tpl",
            outputPath = "$MAIN/$name.kt",
            key = key,
            value = value,
            className = name,
        )
    }

    /** The boxed-view contract spec of a boxed cell. */
    private fun viewSpec(key: KeyFamily): MapTarget {
        val name = "Swiss${key.typeName}Map"
        return MapTarget(
            template = "SwissMapViewSpec.kt.tpl",
            outputPath = "$TEST/${name}ViewSpec.kt",
            key = key,
            value = null,
            className = name,
        )
    }

    private fun spec(
        template: String,
        suffix: String,
        key: KeyFamily,
        value: ValueKind,
    ): MapTarget {
        val name = "${key.typeName}${value.typeName}Map"
        return MapTarget(
            template = template,
            outputPath = "$TEST/$name$suffix.kt",
            key = key,
            value = value,
            className = name,
        )
    }
}
