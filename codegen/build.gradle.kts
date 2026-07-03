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

import io.spine.dependency.test.JUnit
import io.spine.dependency.test.Kotest
import io.spine.gradle.report.license.LicenseReporter

// The template-substitution generator behind the Swiss-family specialization
// matrix (decision DP-7b): readable `.kt.tpl` templates carried as resources,
// rendered by deterministic text substitution into the checked-in sources of
// `:elastic`. A build-time tool, not a published library, so it does NOT apply
// the `kmp-module` convention and carries no Kover (its correctness is enforced
// by its own unit tests plus the `verifyGeneratedSwissMaps` drift gate that
// `:elastic:check` runs on every build). Repositories, group, version, and
// Dokka come from the root `allprojects` block (config convention).
plugins {
    kotlin("jvm")
    id("detekt-code-analysis")
}
LicenseReporter.generateReportIn(project)

kotlin {
    // Matches `BuildSettings.javaVersion` (the plugins block of a module build
    // script cannot reference buildSrc objects, so the value is inlined).
    jvmToolchain(17)
}

dependencies {
    testImplementation(enforcedPlatform(JUnit.bom))
    testImplementation(kotlin("test-junit5"))
    testImplementation(Kotest.assertions)
    testRuntimeOnly(JUnit.Jupiter.engine)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
