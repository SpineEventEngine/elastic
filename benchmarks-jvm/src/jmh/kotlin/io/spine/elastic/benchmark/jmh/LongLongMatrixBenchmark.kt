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

import java.util.concurrent.TimeUnit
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
 * The `Long`→`Long` cell of the Phase 6 comparative matrix: our fully-primitive
 * `LongLongMap` against the boxed `HashMap<Long, Long>` baseline and the four
 * reference-ceiling primitive competitors (fastutil, HPPC, Eclipse Collections,
 * Agrona), swept over size and key distribution.
 *
 * `impl` runs in its own fork, so each measured call site sees exactly one adapter
 * type and stays monomorphic — the boxed baseline never pollutes the primitive
 * maps' type profile, nor vice versa. Every op processes the whole key set per
 * invocation, so the reported figure is nanoseconds per full sweep of `size`
 * entries (the same convention as the Phase 1/5 benchmarks); divide by `size` for
 * per-operation cost.
 *
 * Fairness follows the project gate: each map is pre-sized in its own units,
 * lookups run in a fixed random order, and both a dense and a [CLUSTERED] key set
 * are swept. The primitive competitors are a *ceiling*, not a gate — the committed
 * baseline to beat is `HashMap`.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(3)
// `churn` mutates the shared `Scope.Benchmark` map, so these benchmarks are
// single-threaded by design; pin the thread count so a CLI `-t` override cannot
// turn them into a data race with invalid results.
@Threads(1)
open class LongLongMatrixBenchmark {

    @Param(OURS, HASH_MAP, FASTUTIL, HPPC, ECLIPSE, AGRONA)
    lateinit var impl: String

    @Param("10000", "1000000")
    var size: Int = 0

    @Param(DENSE, CLUSTERED)
    lateinit var dist: String

    private var keys: LongArray = LongArray(0)
    private var shuffledKeys: LongArray = LongArray(0)
    private var missKeys: LongArray = LongArray(0)
    private lateinit var populated: LongLongCell

    @Setup
    fun setUp() {
        val n = size
        keys = longKeys(n, dist)
        shuffledKeys = shuffledLong(keys)
        missKeys = longMissKeys(n, dist)
        val map = createLongLong(impl, n)
        for (key in keys) {
            map.put(key, key + 1)
        }
        check(map.size() == n) { "Expected $n entries in `$impl`, got ${map.size()}." }
        // Correctness gate: a benchmark on a miswired adapter is worthless. Each key
        // stores `key + 1` — never 0, and distinct from the key — so the sum of all hit
        // lookups must equal Σ(key + 1). This catches a silent get/put defect, a
        // key/value swap, or a key-0-reads-absent bug before a number is measured.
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

    /** Random-access hit lookup — the fair lookup gate. */
    @Benchmark
    fun lookupHit(blackhole: Blackhole) {
        val m = populated
        var sink = 0L
        for (key in shuffledKeys) {
            sink += m.get(key)
        }
        blackhole.consume(sink)
    }

    /** Lookup of keys guaranteed absent — the cost of proving a miss. */
    @Benchmark
    fun lookupMiss(blackhole: Blackhole) {
        val m = populated
        var sink = 0L
        for (key in missKeys) {
            sink += m.get(key)
        }
        blackhole.consume(sink)
    }

    /** Build a fresh map pre-sized for `size`, then insert every key. */
    @Benchmark
    fun insertPresized(blackhole: Blackhole) {
        val fresh = createLongLong(impl, size)
        for (key in keys) {
            fresh.put(key, key + 1)
        }
        blackhole.consume(fresh)
    }

    /** Build a fresh default-capacity map and insert every key — folds in resize cost. */
    @Benchmark
    fun insertGrowing(blackhole: Blackhole) {
        val fresh = createLongLong(impl, 0)
        for (key in keys) {
            fresh.put(key, key + 1)
        }
        blackhole.consume(fresh)
    }

    /**
     * Remove then re-insert every key — a size-stable churn cycle (remove + insert cost).
     * Mutates the shared populated map in place; open-addressing maps accumulate tombstones
     * across the iteration's invocations, so periodic tombstone-cleanup rebuilds are part of
     * the measured churn cost (the same for all six impls) — intentional, not an oversight.
     */
    @Benchmark
    fun churn(blackhole: Blackhole) {
        val m = populated
        for (key in shuffledKeys) {
            m.remove(key)
            m.put(key, key + 1)
        }
        blackhole.consume(m)
    }
}
