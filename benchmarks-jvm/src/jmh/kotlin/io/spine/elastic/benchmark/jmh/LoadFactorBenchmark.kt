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

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import org.openjdk.jmh.annotations.Benchmark
import org.openjdk.jmh.annotations.BenchmarkMode
import org.openjdk.jmh.annotations.Fork
import org.openjdk.jmh.annotations.Measurement
import org.openjdk.jmh.annotations.Mode
import org.openjdk.jmh.annotations.OutputTimeUnit
import org.openjdk.jmh.annotations.Param
import org.openjdk.jmh.annotations.Scope
import org.openjdk.jmh.annotations.Setup
import org.openjdk.jmh.annotations.State
import org.openjdk.jmh.annotations.Threads
import org.openjdk.jmh.annotations.Warmup
import org.openjdk.jmh.infra.Blackhole

/**
 * Lookup cost as a function of **load factor**, for the two competitors that can be
 * *held* at a high load — fastutil and HPPC, whose load factor tunes up to 0.99.
 * This is the Phase 6 answer to "how does probe cost grow as the table fills toward
 * 0.99".
 *
 * ### Why only these two
 *
 * Our SwissTable-family maps run at a **fixed** maximum load (`7/8 = 0.875`, then
 * they grow), and `HashMap` resizes at `0.75` — neither can be *held* at an
 * arbitrary load, so they are fixed reference points (their 1M lookup numbers come
 * from [LongLongMatrixBenchmark]), not sweepable here. **Agrona is excluded too: its
 * load factor is capped at 0.9** (its constructor rejects a higher value), so it
 * cannot reach the ≥0.95 points this sweep targets — its lookup at its own load is
 * covered by the main matrix. The paper structures (`FunnelLongMap`,
 * `ElasticLongMap`) are the ones designed for ≈0.99; their high-load behavior is
 * covered by their own probe-bound specs, not this wall-clock sweep.
 *
 * ### Hitting a target load on a power-of-two table
 *
 * A power-of-two open-addressing table can only sit at loads in `(lf_max/2, lf_max]`
 * — capacity doubles at each boundary. So the backing table is pinned at `2^20` slots
 * by a **constant** construction hint (`PINNED_HINT`, sized for the top load in a
 * `2^20` table at construction factor `0.99`) that does **not** depend on the swept
 * `loadFactor` — every point on the axis builds the *same* `2^20`-slot table. Each
 * point then inserts `fill = round(loadFactor · 2^20)` entries (always below the
 * table's resize threshold), so the achieved load is exactly `fill / 2^20 =
 * loadFactor` and cannot vary with capacity. Every invocation performs the **same**
 * `2^20` random-access lookups (cycling the present keys), so scores are directly
 * comparable across the axis: the only thing changing is probe-chain length.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(3)
// Single-threaded by design (shared setup state, no synchronization); pin the
// thread count so a CLI `-t` override cannot invalidate the sweep.
@Threads(1)
open class LoadFactorBenchmark {

    @Param(FASTUTIL, HPPC)
    lateinit var impl: String

    @Param("0.50", "0.75", "0.90", "0.95", "0.99")
    var loadFactor: Double = 0.0

    private var shuffledKeys: LongArray = LongArray(0)
    private var fill: Int = 0
    private lateinit var populated: LongLongCell

    @Setup
    fun setUp() {
        fill = (loadFactor * PINNED_CAPACITY).roundToInt()
        val keys = LongArray(fill) { it.toLong() }
        shuffledKeys = shuffledLong(keys)
        // Capacity is fixed at 2^20 by a load-factor-independent hint, so the achieved
        // load is exactly `fill / 2^20 = loadFactor`.
        val map = createAtMaxLoad(impl)
        for (key in keys) {
            map.put(key, key + 1)
        }
        check(map.size() == fill) { "Expected $fill entries in `$impl`, got ${map.size()}." }
        // Correctness gate (mirrors the matrix benchmarks): each key stores `key + 1`
        // (never 0, distinct from the key), so the sum of all hit lookups must equal
        // Σ(key + 1) — fail fast on any mis-constructed or miswired adapter rather than
        // measuring wrong behavior.
        var hitSum = 0L
        for (key in keys) {
            hitSum += map.get(key)
        }
        val expected = keys.sum() + keys.size // Σ(key + 1)
        check(hitSum == expected) {
            "Adapter `$impl` returned wrong values: hit sum $hitSum != $expected."
        }
        populated = map
    }

    /** Exactly `2^20` random-access hit lookups, cycling the present keys — load-comparable. */
    @Benchmark
    fun lookupHit(blackhole: Blackhole) {
        val m = populated
        val keys = shuffledKeys
        val n = keys.size
        var idx = 0
        var sink = 0L
        repeat(PINNED_CAPACITY) {
            sink += m.get(keys[idx])
            idx++
            if (idx == n) {
                idx = 0
            }
        }
        blackhole.consume(sink)
    }
}

/**
 * A [LongLongCell] for one of the high-load-capable competitors, whose backing table
 * is pinned at `2^20` slots by a constant [PINNED_HINT] (expected-elements sizing at
 * factor `0.99`) — independent of the swept load factor. Only fastutil and HPPC are
 * supported — Agrona's load factor is capped at 0.9, so it cannot be held at this
 * benchmark's high-load points.
 */
private fun createAtMaxLoad(impl: String): LongLongCell = when (impl) {
    FASTUTIL -> object : LongLongCell {
        private val map = Long2LongOpenHashMap(PINNED_HINT, MAX_LOAD_F)
        override fun put(key: Long, value: Long) { map.put(key, value) }
        override fun get(key: Long): Long = map.get(key)
        override fun remove(key: Long) { map.remove(key) }
        override fun size(): Int = map.size
    }
    HPPC -> object : LongLongCell {
        private val map = com.carrotsearch.hppc.LongLongHashMap(PINNED_HINT, MAX_LOAD_D)
        override fun put(key: Long, value: Long) { map.put(key, value) }
        override fun get(key: Long): Long = map.get(key)
        override fun remove(key: Long) { map.remove(key) }
        override fun size(): Int = map.size()
    }
    else -> throw IllegalArgumentException("Load factor is not sweepable for `$impl`.")
}

/** The pinned table capacity — the same `2^20` slots at every point on the sweep. */
private const val PINNED_CAPACITY = 1 shl 20

/** The maximum load factor as a `float` for the fastutil constructor. */
private const val MAX_LOAD_F = 0.99f

/** The maximum load factor as a `double` for the HPPC constructor. */
private const val MAX_LOAD_D = 0.99

/**
 * The constant expected-elements hint. Both fastutil and HPPC size their table to
 * `nextPow2(ceil(hint / loadFactor))`; `ceil(1038090 / 0.99) = 2^20`, so this hint
 * (the top load in a `2^20` table) always yields a `2^20`-slot table — and, being a
 * constant, the same table for every swept load factor. Every `fill ≤ PINNED_HINT`
 * then sits below the resize threshold, so the achieved load is `fill / 2^20`.
 */
private val PINNED_HINT = (MAX_LOAD_D * PINNED_CAPACITY).roundToInt()
