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

@file:Suppress("unused") // Source set `val`s are used implicitly.

import io.gitlab.arturbosch.detekt.Detekt
import io.spine.dependency.kotlinx.AtomicFu
import io.spine.dependency.kotlinx.Coroutines
import io.spine.dependency.local.Base
import io.spine.dependency.test.Jol
import io.spine.dependency.test.Kotest
import io.spine.dependency.test.Lincheck
import io.spine.gradle.report.license.LicenseReporter
import org.jetbrains.dokka.gradle.tasks.DokkaGenerateTask
import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask

plugins {
    `kmp-module`
}
LicenseReporter.generateReportIn(project)

kotlin {
    // `kmp-module` configures the JVM target plus the common/JVM test stack
    // (`kotlin.test` + Kotest). Add the Native targets on top (decision DP-2).
    // KSP (DP-7) is re-applied in Phase 1 when the generator module exists.
    macosArm64()
    linuxX64()
    linuxArm64()
    mingwX64()
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        val commonTest by getting {
            dependencies {
                // DP-5: tests use the `kotlin.test` runner with Kotest assertions.
                // `kmp-module` wires the Kotest framework engine, so add the
                // multiplatform `kotlin.test` artifact for the `@Test` runner.
                implementation(kotlin("test"))
                implementation("io.kotest:kotest-property:${Kotest.version}")
                implementation(
                    "org.jetbrains.kotlinx:kotlinx-coroutines-test:${Coroutines.version}"
                )
            }
        }
        val jvmTest by getting {
            dependencies {
                // Bind `kotlin.test` to JUnit 5 on the JVM so `kotlin.test.Test`
                // resolves at compile time regardless of the framework
                // auto-detection (which resolves locally but not in CI's clean
                // environment); kmp-module already wires the JUnit 5 engine.
                implementation(kotlin("test-junit5"))
                // JOL (Java Object Layout) — used only by the retained-footprint
                // measurement (`MemoryFootprintSpec`) to size each map's object
                // graph exactly, on the JVM. Test-scoped; not a published dependency.
                implementation(Jol.lib)
                // Lincheck — linearizability tests of the single-writer /
                // multi-reader map (`SingleWriterSwissLongMapLincheckSpec`).
                // Concurrency testing is JVM-only by nature; test-scoped.
                implementation(Lincheck.lib)
            }
        }
    }
}

// coroutines-test and kotest pull conflicting transitive `atomicfu` versions
// (0.23.1 / 0.26.1) into the Native test klib compile, and KMP klib resolution
// fails on version conflicts rather than picking the highest. Force config's
// resolvable version across all configurations.
configurations.all {
    resolutionStrategy {
        force(AtomicFu.lib)
        // Lincheck (a `jvmTest` dependency) requests an older `atomicfu-jvm`
        // than the version forced above, and a newer Byte Buddy than
        // `kotlinx-coroutines-debug` (pulled by Kotest) does. The build fails
        // on version conflicts, so align both families explicitly: atomicfu to
        // config's version, Byte Buddy to Lincheck's (the highest requested).
        force("${AtomicFu.std}-jvm:${AtomicFu.version}")
        force(Lincheck.byteBuddy, Lincheck.byteBuddyAgent)
        // `base-testlib` (pulled into `jvmTest` by `kmp-module`) transitively depends on an
        // older `spine-annotations` than the `Base` module this project targets. Align it to
        // `Base`'s version so resolution uses the already-cached artifact instead of trying to
        // fetch the stale transitive version from GitHub Packages.
        force(Base.annotations)
    }
}

// `kmp-module` wires the JUnit 5 engine for the JVM target; select the JUnit
// Platform so the JVM test task runs it (and `kotlin.test` binds to JUnit 5).
tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

// ---------------------------------------------------------------------------
// Swiss-family code generation (decision DP-7b).
//
// The `:codegen` module renders `.kt.tpl` templates into the checked-in
// sources of the specialization matrix. `generateSwissMaps` is manual — plain
// `build` never generates; `verifyGeneratedSwissMaps` re-renders in memory on
// every `check` and fails the build when a checked-in file drifts from its
// template.
// ---------------------------------------------------------------------------

val codegenTool: Configuration by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
    }
}

dependencies {
    codegenTool(project(":codegen"))
}

val codegenMain = "io.spine.elastic.codegen.MainKt"
val moduleDirOption = "--module-dir"

val generateSwissMaps by tasks.registering(JavaExec::class) {
    group = "codegen"
    description = "Regenerates the Swiss-family map sources and specs from templates."
    classpath = codegenTool
    mainClass.set(codegenMain)
    args("generate", moduleDirOption, layout.projectDirectory.asFile.absolutePath)
}

val verifyGeneratedSwissMaps by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Fails the build when a checked-in generated file drifts from its template."
    classpath = codegenTool
    mainClass.set(codegenMain)
    args("check", moduleDirOption, layout.projectDirectory.asFile.absolutePath)
    argumentProviders.add(
        CommandLineArgumentProvider {
            val report = layout.buildDirectory.file("reports/codegen/drift.txt")
            listOf("--report", report.get().asFile.absolutePath)
        },
    )
    // The gate always runs: a sub-second in-memory compare must never be
    // skipped by an incomplete up-to-date model, and it must never be cached.
    outputs.upToDateWhen { false }
    mustRunAfter(generateSwissMaps)
}

tasks.named("check") {
    dependsOn(verifyGeneratedSwissMaps)
}

// `generateSwissMaps` writes into `src/`; order every src-reading task after
// it, so that a single invocation such as `gradlew generateSwissMaps build`
// never compiles stale sources (with parallel execution the compile tasks are
// otherwise eligible while the generator still waits for the `:codegen` jar).
tasks.withType<KotlinCompilationTask<*>>().configureEach {
    mustRunAfter(generateSwissMaps)
}
tasks.withType<Detekt>().configureEach {
    mustRunAfter(generateSwissMaps)
}
tasks.withType<DokkaGenerateTask>().configureEach {
    mustRunAfter(generateSwissMaps)
}
tasks.withType<Jar>().configureEach {
    mustRunAfter(generateSwissMaps)
}
