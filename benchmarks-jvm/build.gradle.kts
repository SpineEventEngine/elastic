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

import io.spine.dependency.test.Jol
import io.spine.gradle.report.license.LicenseReporter

// The raw-JMH second benchmark tier: JVM-only benchmarks written against JMH's
// own annotations, for the multi-threaded read-scaling and mixed-load
// benchmarks that kotlinx-benchmark's common facade cannot express (it exposes
// no `@Threads`/`@Group`). Like `benchmarks`, this is a harness module, not a
// published library, so it does NOT apply the `kmp-module` convention.
// Repositories, group, version, and Dokka come from the root `allprojects`
// block (config convention). Benchmark sources live in `src/jmh/kotlin`, the
// source set provided by the `me.champeau.jmh` plugin.
plugins {
    kotlin("jvm")
    id("me.champeau.jmh") version "0.7.3"
    // Version pinned to config's Kotlin (io.spine.dependency.lib.Kotlin) — the
    // plugins block can't reference buildSrc objects.
    kotlin("plugin.allopen") version "2.3.21"
}
LicenseReporter.generateReportIn(project)

// JMH generates harness classes that subclass the `@State` classes (and pad
// them), so those must be `open`.
allOpen {
    annotation("org.openjdk.jmh.annotations.State")
}

kotlin {
    jvmToolchain(17)
}

// Competitor primitive-map libraries, benchmarked as a *reference ceiling* for the
// Phase 6 matrix (see `docs/benchmarking.md`). These are JVM-only and benchmark-only:
// they are on the `jmh` source set, never on the published `elastic` module. Versions
// are pinned here (not in the `io.spine.dependency.*` catalog) because they are
// one-off measurement peers, not project dependencies. All four run on the Java 17
// toolchain. Verified coordinates (mid-2026):
//   - fastutil          it.unimi.dsi:fastutil:8.5.18
//   - HPPC              com.carrotsearch:hppc:0.10.0
//   - Eclipse Collections org.eclipse.collections:eclipse-collections(-api):13.0.0
//   - Agrona           org.agrona:agrona:2.5.0
val fastutilVersion = "8.5.18"
val hppcVersion = "0.10.0"
val eclipseCollectionsVersion = "13.0.0"
val agronaVersion = "2.5.0"

dependencies {
    // The KMP project dependency resolves to its JVM variant here.
    jmh(project(":elastic"))

    // Reference-ceiling competitors for the comparative matrix.
    jmh("it.unimi.dsi:fastutil:$fastutilVersion")
    jmh("com.carrotsearch:hppc:$hppcVersion")
    jmh("org.eclipse.collections:eclipse-collections-api:$eclipseCollectionsVersion")
    jmh("org.eclipse.collections:eclipse-collections:$eclipseCollectionsVersion")
    jmh("org.agrona:agrona:$agronaVersion")

    // JOL (Java Object Layout) for the exact retained-footprint report; see the
    // `footprintReport` task below. Test/benchmark-scoped, never published.
    jmh(Jol.lib)
}

// ---------------------------------------------------------------------------
// Retained-footprint report (JOL).
//
// A plain `main()` in the `jmh` source set (so it shares the competitor
// classpath) that measures the exact retained heap of every map in the matrix
// with JOL and writes a Markdown + TSV table under `build/reports/footprint/`.
// This is the authoritative *memory* half of the Phase 6 matrix — deterministic,
// fast, and run with `./gradlew :benchmarks-jvm:footprintReport`. The time half
// is the JMH benchmarks in this module.
// ---------------------------------------------------------------------------
val footprintReport by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Writes the retained-heap footprint matrix (ours vs stdlib + competitors)."
    val jmhSourceSet = sourceSets["jmh"]
    classpath = jmhSourceSet.runtimeClasspath
    mainClass.set("io.spine.elastic.benchmark.jmh.FootprintReportKt")
    argumentProviders.add(
        CommandLineArgumentProvider {
            val out = layout.buildDirectory.dir("reports/footprint").get().asFile
            listOf(out.absolutePath)
        },
    )
}

jmh {
    warmupIterations.set(5)
    iterations.set(5)
    fork.set(3)
    warmup.set("1s")
    timeOnIteration.set("1s")
    resultFormat.set("JSON")
    resultsFile.set(layout.buildDirectory.file("reports/jmh/results.json"))
}
