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

package io.spine.elastic.benchmark.jmh

import io.spine.elastic.IntIntMap
import io.spine.elastic.LongLongMap
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap
import java.io.File
import java.util.Locale
import org.agrona.collections.Hashing
import org.agrona.collections.Int2IntHashMap
import org.agrona.collections.Long2LongHashMap
import org.openjdk.jol.info.GraphLayout

/**
 * The **memory** half of the Phase 6 matrix: the exact retained heap of every map,
 * measured with JOL (Java Object Layout) — deterministic, not a GC estimate —
 * reported as bytes per entry and as a ratio against the boxed `HashMap` baseline.
 *
 * Each map is built raw (no adapter wrapper, so JOL measures only the map's own
 * object graph), pre-sized **in its own units** for the same entry count `n`, and
 * filled with dense keys. `n` is the `7/8` load of a `2^18`-slot table, so our
 * SwissTable-family maps sit exactly at capacity with no power-of-two slack; the
 * other maps hold the same `n` entries but land at whatever load their own resize
 * policy dictates, and that capacity slack is part of the measured footprint. This
 * is the same-entry-count, own-units comparison — not a matched load factor — and
 * uses the same `n` as the library's own `MemoryFootprintSpec` guard.
 *
 * Run with `./gradlew :benchmarks-jvm:footprintReport`; the Markdown + TSV land in
 * `benchmarks-jvm/build/reports/footprint/`.
 */
fun main(args: Array<String>) {
    val outDir = File(args.firstOrNull() ?: "build/reports/footprint")
    outDir.mkdirs()

    val n = LOAD_NUMERATOR * (1 shl LOG2_CAPACITY) / LOAD_DENOMINATOR
    val longLong = ALL_IMPLS.map { impl -> measure(impl, n) { buildLongLong(impl, n) } }
    val intInt = ALL_IMPLS.map { impl -> measure(impl, n) { buildIntInt(impl, n) } }

    val markdown = renderMarkdown(n, longLong, intInt)
    val tsv = renderTsv(longLong, intInt)
    File(outDir, "footprint.md").writeText(markdown)
    File(outDir, "footprint.tsv").writeText(tsv)
    println(markdown)
    println("Wrote ${File(outDir, "footprint.md")} and ${File(outDir, "footprint.tsv")}")
}

/** One measured cell: the exact retained total and the (unrounded) bytes per entry. */
private data class Footprint(val impl: String, val totalBytes: Long, val bytesPerEntry: Double)

private inline fun measure(impl: String, entries: Int, build: () -> Any): Footprint {
    val map = build()
    val total = GraphLayout.parseInstance(map).totalSize()
    return Footprint(impl, total, total.toDouble() / entries)
}

private fun buildLongLong(impl: String, n: Int): Any = when (impl) {
    OURS -> LongLongMap(n).apply { for (i in 0 until n) put(i.toLong(), i.toLong()) }
    HASH_MAP -> HashMap<Long, Long>((n / JDK_LOAD).toInt() + 1)
        .apply { for (i in 0 until n) put(i.toLong(), i.toLong()) }
    FASTUTIL -> Long2LongOpenHashMap(n).apply { for (i in 0 until n) put(i.toLong(), i.toLong()) }
    HPPC -> com.carrotsearch.hppc.LongLongHashMap(n)
        .apply { for (i in 0 until n) put(i.toLong(), i.toLong()) }
    ECLIPSE -> org.eclipse.collections.impl.map.mutable.primitive.LongLongHashMap(n)
        .apply { for (i in 0 until n) put(i.toLong(), i.toLong()) }
    AGRONA -> Long2LongHashMap(agronaSlots(n), Hashing.DEFAULT_LOAD_FACTOR, Long.MIN_VALUE)
        .apply { for (i in 0 until n) put(i.toLong(), i.toLong()) }
    else -> throw IllegalArgumentException("Unknown implementation: `$impl`.")
}

private fun buildIntInt(impl: String, n: Int): Any = when (impl) {
    OURS -> IntIntMap(n).apply { for (i in 0 until n) put(i, i) }
    HASH_MAP -> HashMap<Int, Int>((n / JDK_LOAD).toInt() + 1)
        .apply { for (i in 0 until n) put(i, i) }
    FASTUTIL -> Int2IntOpenHashMap(n).apply { for (i in 0 until n) put(i, i) }
    HPPC -> com.carrotsearch.hppc.IntIntHashMap(n).apply { for (i in 0 until n) put(i, i) }
    ECLIPSE -> org.eclipse.collections.impl.map.mutable.primitive.IntIntHashMap(n)
        .apply { for (i in 0 until n) put(i, i) }
    AGRONA -> Int2IntHashMap(agronaSlots(n), Hashing.DEFAULT_LOAD_FACTOR, Int.MIN_VALUE)
        .apply { for (i in 0 until n) put(i, i) }
    else -> throw IllegalArgumentException("Unknown implementation: `$impl`.")
}

private fun renderMarkdown(n: Int, longLong: List<Footprint>, intInt: List<Footprint>): String {
    val baselineLong = longLong.first { it.impl == HASH_MAP }.totalBytes
    val baselineInt = intInt.first { it.impl == HASH_MAP }.totalBytes
    val rows = ALL_IMPLS.joinToString("\n") { impl ->
        val ll = longLong.first { it.impl == impl }
        val ii = intInt.first { it.impl == impl }
        // Ratios are computed from the exact retained totals, not the displayed
        // (rounded) bytes-per-entry, so they never overstate the win. `Locale.ROOT`
        // keeps the '.' decimal separator on every machine (a comma locale would
        // otherwise make the committed report non-reproducible).
        "| %-8s | %6.1f | %s | %6.1f | %s |".format(
            Locale.ROOT, impl, ll.bytesPerEntry, ratio(baselineLong, ll.totalBytes),
            ii.bytesPerEntry, ratio(baselineInt, ii.totalBytes),
        )
    }
    return buildString {
        appendLine("# Retained-heap footprint (JOL), n = $n entries")
        appendLine()
        appendLine(
            "Bytes per entry (rounded to 0.1 for display) — each map pre-sized in its own " +
                "units for the same entry count `n` (loads differ by each map's resize " +
                "policy; capacity slack is included in the footprint).",
        )
        appendLine(
            "Ratio is versus the boxed `HashMap` baseline, computed from the **exact** " +
                "retained byte totals (higher = more compact), so display rounding never " +
                "inflates it.",
        )
        appendLine()
        appendLine("| impl | Long→Long B/entry | vs HashMap | Int→Int B/entry | vs HashMap |")
        appendLine("|------|-------------------|-----------|-----------------|-----------|")
        appendLine(rows)
    }
}

private fun renderTsv(longLong: List<Footprint>, intInt: List<Footprint>): String = buildString {
    appendLine("impl\tcell\ttotalBytes\tbytesPerEntry")
    longLong.forEach {
        appendLine("${it.impl}\tLongLong\t${it.totalBytes}\t${"%.2f".format(Locale.ROOT, it.bytesPerEntry)}")
    }
    intInt.forEach {
        appendLine("${it.impl}\tIntInt\t${it.totalBytes}\t${"%.2f".format(Locale.ROOT, it.bytesPerEntry)}")
    }
}

/** The compactness ratio from exact retained totals: how many times smaller than the baseline. */
private fun ratio(baselineTotal: Long, valueTotal: Long): String =
    if (valueTotal == 0L) "n/a"
    else "%.2fx".format(Locale.ROOT, baselineTotal.toDouble() / valueTotal)

private const val LOG2_CAPACITY = 18
private const val LOAD_NUMERATOR = 7
private const val LOAD_DENOMINATOR = 8
private const val JDK_LOAD = 0.75
