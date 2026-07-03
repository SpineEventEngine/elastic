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

import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.io.TempDir

/**
 * Tests of the drift-reporting paths of [DriftCheck] over a stub module layout
 * on disk: the clean run, the missing file, the drifted file with its
 * first-divergence excerpt, header-only classification, excerpt truncation,
 * and CRLF tolerance.
 */
@DisplayName("`DriftCheck` should")
internal class DriftCheckSpec {

    @TempDir
    lateinit var moduleDir: Path

    /** Writes every target's rendered text into the stub module. */
    private fun generateAll() {
        SwissFamily.targets.forEach { target ->
            val file = moduleDir.resolve(target.outputPath)
            file.parent.createDirectories()
            file.writeText(Templates.render(target))
        }
    }

    private fun report(): Path = moduleDir.resolve("drift-report.txt")

    @Test
    fun `pass and say so when every file matches its render`() {
        generateAll()
        DriftCheck.run(moduleDir, report()) shouldBe 0
        report().readText() shouldContain
            "All ${SwissFamily.targets.size} generated file(s) match their templates."
    }

    @Test
    fun `fail reporting a missing file with the remedy command`() {
        generateAll()
        val victim = SwissFamily.targets.first()
        Files.delete(moduleDir.resolve(victim.outputPath))
        DriftCheck.run(moduleDir, report()) shouldBe 1
        val text = report().readText()
        text shouldContain "${victim.outputPath}: missing"
        text shouldContain "generateSwissMaps"
    }

    @Test
    fun `fail on a drifted body line with an expected-actual excerpt`() {
        generateAll()
        val victim = SwissFamily.targets.first()
        val file = moduleDir.resolve(victim.outputPath)
        file.writeText(file.readText().replace("entryCount--", "entryCount -= 1"))
        DriftCheck.run(moduleDir, report()) shouldBe 1
        val text = report().readText()
        text shouldContain "${victim.outputPath}: drift from line"
        text shouldContain "expected:"
        text shouldContain "entryCount--"
        text shouldContain "actual:"
        text shouldContain "entryCount -= 1"
        text shouldNotContain "header only"
    }

    @Test
    fun `classify drift confined to the copyright header`() {
        generateAll()
        val victim = SwissFamily.targets.first()
        val file = moduleDir.resolve(victim.outputPath)
        file.writeText(file.readText().replace("Copyright 2026", "Copyright 2027"))
        DriftCheck.run(moduleDir, report()) shouldBe 1
        report().readText() shouldContain "header only"
    }

    @Test
    fun `truncate long excerpts and count the rest`() {
        generateAll()
        val victim = SwissFamily.targets.first()
        val file = moduleDir.resolve(victim.outputPath)
        val mangled = file.readText()
            .lines()
            .joinToString("\n") { line -> if (line.startsWith("    ")) "$line " else line }
        val changed = Templates.render(victim).lines()
            .count { it.startsWith("    ") }
        changed shouldBeGreaterThan DriftCheckSpecConstants.EXCERPT_LIMIT
        file.writeText(mangled)
        DriftCheck.run(moduleDir, report()) shouldBe 1
        report().readText() shouldContain "… and"
    }

    @Test
    fun `tolerate CRLF line endings in a checked-in file`() {
        generateAll()
        val victim = SwissFamily.targets.first()
        val file = moduleDir.resolve(victim.outputPath)
        file.writeText(file.readText().replace("\n", "\r\n"))
        DriftCheck.run(moduleDir, report()) shouldBe 0
    }
}

/** Mirror of the private excerpt limit; keep in sync with [DriftCheck]. */
private object DriftCheckSpecConstants {
    const val EXCERPT_LIMIT = 10
}
