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
import java.nio.file.Paths
import kotlin.system.exitProcess

/**
 * The command-line entry of the generator.
 *
 * Modes:
 * - `generate --module-dir <dir>` — renders every target and (re)writes the
 *   files under the `:elastic` module directory that differ; idempotent.
 * - `check --module-dir <dir> [--report <file>]` — renders in memory, diffs
 *   against the checked-in files, and exits non-zero on drift.
 */
fun main(args: Array<String>) {
    val mode = args.firstOrNull() ?: usage()
    val options = parseOptions(args.drop(1))
    val moduleDir = Paths.get(
        options["--module-dir"] ?: usage(),
    ).toAbsolutePath().normalize()
    when (mode) {
        "generate" -> generate(moduleDir)
        "check" -> exitProcess(DriftCheck.run(moduleDir, options["--report"]?.let(Paths::get)))
        else -> usage()
    }
}

/** Renders every target and writes files whose content changed. */
private fun generate(moduleDir: Path) {
    var written = 0
    SwissFamily.targets.forEach { target ->
        val rendered = Templates.render(target)
        val file = moduleDir.resolve(target.outputPath)
        val current = if (Files.exists(file)) {
            TemplateEngine.normalize(Files.readString(file, Charsets.UTF_8))
        } else {
            null
        }
        if (rendered != current) {
            file.parent?.let(Files::createDirectories)
            Files.writeString(file, rendered)
            println("Generated ${target.outputPath}")
            written++
        }
    }
    println("$written of ${SwissFamily.targets.size} generated file(s) (re)written.")
}

/** Parses `--name value` pairs; malformed input surfaces the usage text. */
private fun parseOptions(args: List<String>): Map<String, String> {
    val options = mutableMapOf<String, String>()
    var index = 0
    while (index < args.size) {
        val name = args[index]
        if (!name.startsWith("--") || index + 1 >= args.size) {
            System.err.println("Malformed option `$name`; expected `--name value` pairs.")
            usage()
        }
        options[name] = args[index + 1]
        index += 2
    }
    return options
}

/** Prints usage and terminates. */
private fun usage(): Nothing {
    System.err.println(
        "Usage: (generate | check) --module-dir <elastic-module-dir> [--report <file>]",
    )
    exitProcess(2)
}
