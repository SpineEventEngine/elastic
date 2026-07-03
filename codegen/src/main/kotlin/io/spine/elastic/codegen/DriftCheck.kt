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

import java.nio.file.Files
import java.nio.file.Path

/**
 * The `check` mode: renders every target in memory and diffs it against the
 * checked-in file, reporting drift without touching the working tree.
 */
internal object DriftCheck {

    /** How many differing lines to show per drifted file. */
    private const val EXCERPT_LIMIT = 10

    /**
     * Checks all targets under [moduleDir]; writes the report to [reportPath]
     * (if given) and to the console.
     *
     * @return the process exit code: `0` when clean, `1` on any drift
     */
    fun run(moduleDir: Path, reportPath: Path?): Int {
        val drifted = SwissFamily.targets.mapNotNull { target ->
            describeDrift(moduleDir, target)
        }
        val report = if (drifted.isEmpty()) {
            "All ${SwissFamily.targets.size} generated file(s) match their templates."
        } else {
            drifted.joinToString("\n\n") +
                "\n\n${drifted.size} generated file(s) drifted from their templates. " +
                "Run `./gradlew :elastic:generateSwissMaps` and commit the result."
        }
        reportPath?.let { path ->
            path.parent?.let(Files::createDirectories)
            Files.writeString(path, report + "\n")
        }
        return if (drifted.isEmpty()) {
            println(report)
            0
        } else {
            System.err.println(report)
            1
        }
    }

    /** Describes [target]'s drift under [moduleDir], or `null` when clean. */
    private fun describeDrift(moduleDir: Path, target: MapTarget): String? {
        val expected = Templates.render(target)
        val file = moduleDir.resolve(target.outputPath)
        if (!Files.exists(file)) {
            return "${target.outputPath}: missing — run `./gradlew :elastic:generateSwissMaps`."
        }
        val actual = TemplateEngine.normalize(Files.readString(file, Charsets.UTF_8))
        return if (expected == actual) {
            null
        } else {
            excerpt(target.outputPath, expected.split("\n"), actual.split("\n"))
        }
    }

    /** Formats the first differing lines of a drifted file. */
    private fun excerpt(path: String, expected: List<String>, actual: List<String>): String {
        val lines = StringBuilder()
        val total = maxOf(expected.size, actual.size)
        var shown = 0
        var firstDiff = -1
        for (index in 0 until total) {
            val e = expected.getOrNull(index)
            val a = actual.getOrNull(index)
            if (e == a) {
                continue
            }
            if (firstDiff < 0) {
                firstDiff = index + 1
            }
            if (shown < EXCERPT_LIMIT) {
                lines.append("\n  line ${index + 1}:")
                lines.append("\n    expected: ${e ?: "<end of file>"}")
                lines.append("\n      actual: ${a ?: "<end of file>"}")
            }
            shown++
        }
        val scope = if (headerOnly(expected, actual)) {
            " (header only — update the template header, then regenerate)"
        } else {
            ""
        }
        val suffix = if (shown > EXCERPT_LIMIT) "\n  … and ${shown - EXCERPT_LIMIT} more" else ""
        return "$path: drift from line $firstDiff$scope$lines$suffix"
    }

    /** Tells whether every difference sits above the `package` declaration. */
    private fun headerOnly(expected: List<String>, actual: List<String>): Boolean {
        val packageAt = expected.indexOfFirst { it.startsWith("package ") }
        if (packageAt < 0 || expected.size != actual.size) {
            return false
        }
        return (packageAt until expected.size).all { expected[it] == actual[it] }
    }
}
