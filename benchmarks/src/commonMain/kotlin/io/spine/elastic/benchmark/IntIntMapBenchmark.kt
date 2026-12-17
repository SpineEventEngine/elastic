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

package io.spine.elastic.benchmark

import io.spine.elastic.IntHasher
import io.spine.elastic.IntIntMap
import kotlinx.benchmark.Benchmark
import kotlinx.benchmark.BenchmarkMode
import kotlinx.benchmark.BenchmarkTimeUnit
import kotlinx.benchmark.Blackhole
import kotlinx.benchmark.Measurement
import kotlinx.benchmark.Mode
import kotlinx.benchmark.OutputTimeUnit
import kotlinx.benchmark.Param
import kotlinx.benchmark.Scope
import kotlinx.benchmark.Setup
import kotlinx.benchmark.State
import kotlinx.benchmark.Warmup

/**
 * Measurements of [IntIntMap], the densest cell of the specialization matrix
 * (`Int` keys *and* `Int` values — 8 bytes per entry of key/value payload where
 * `LongLongMap` carries 16), against the boxed `HashMap<Int, Int>` baseline.
 *
 * The boxed baseline lives in this class (rather than a separate stdlib
 * benchmark) so the representative `Int`-axis comparison is self-contained; the
 * full per-cell benchmark matrix is a later, separate exercise. Same sizes and
 * key regimen as the sibling benchmarks; lookups sum the returned `Int` into a
 * sink consumed once through the [Blackhole], keeping the hot path free of
 * boxing. `lookupHitShuffled` is the fair random-access gate (see
 * [SwissLongMapBenchmark]); the `FastHash` arm quantifies [IntHasher.Fibonacci]
 * against the default finalizer, exactly like the `LongLongMap` benchmark.
 * `iterate` / `iterateBoxed` contrast a full non-boxing [IntIntMap.forEach]
 * traversal against the boxed `HashMap` entry-set walk.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(BenchmarkTimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 1, timeUnit = BenchmarkTimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = BenchmarkTimeUnit.SECONDS)
class IntIntMapBenchmark {

    @Param("10000", "1000000")
    var size: Int = 0

    private var keys: IntArray = IntArray(0)
    private var shuffledKeys: IntArray = IntArray(0)
    private var map: IntIntMap = IntIntMap()
    private var fibonacciMap: IntIntMap = IntIntMap()
    private var boxed: HashMap<Int, Int> = HashMap()

    @Setup
    fun setup() {
        val n = size
        keys = IntArray(n) { it }
        shuffledKeys = shuffle(keys)
        val prepared = IntIntMap(expectedSize = n)
        for (key in keys) {
            prepared.put(key, key)
        }
        map = prepared
        // Same map but with the single-multiply Fibonacci hasher instead of the
        // default fmix64 (two multiplies) — to quantify the hash's in-cache cost.
        val fibonacci = IntIntMap(expectedSize = n, hasher = IntHasher.Fibonacci)
        for (key in keys) {
            fibonacci.put(key, key)
        }
        fibonacciMap = fibonacci
        val reference = HashMap<Int, Int>((n / JDK_LOAD_FACTOR).toInt() + 1)
        for (key in keys) {
            reference[key] = key
        }
        boxed = reference
    }

    @Benchmark
    fun lookupHitShuffled(blackhole: Blackhole) {
        val m = map
        var sink = 0
        for (key in shuffledKeys) {
            sink += m[key]
        }
        blackhole.consume(sink)
    }

    @Benchmark
    fun lookupHitShuffledFastHash(blackhole: Blackhole) {
        val m = fibonacciMap
        var sink = 0
        for (key in shuffledKeys) {
            sink += m[key]
        }
        blackhole.consume(sink)
    }

    @Benchmark
    fun lookupHitShuffledBoxed(blackhole: Blackhole) {
        val m = boxed
        var sink = 0
        for (key in shuffledKeys) {
            sink += m[key] ?: 0
        }
        blackhole.consume(sink)
    }

    @Benchmark
    fun iterate(blackhole: Blackhole) {
        val m = map
        var sink = 0
        m.forEach { key, value -> sink += key xor value }
        blackhole.consume(sink)
    }

    @Benchmark
    fun iterateBoxed(blackhole: Blackhole) {
        val m = boxed
        var sink = 0
        for ((key, value) in m) {
            sink += key xor value
        }
        blackhole.consume(sink)
    }

    @Benchmark
    fun insertAllPresized(blackhole: Blackhole) {
        val fresh = IntIntMap(expectedSize = size)
        for (key in keys) {
            fresh.put(key, key)
        }
        blackhole.consume(fresh)
    }

    @Benchmark
    fun insertAllPresizedBoxed(blackhole: Blackhole) {
        val fresh = HashMap<Int, Int>((size / JDK_LOAD_FACTOR).toInt() + 1)
        for (key in keys) {
            fresh[key] = key
        }
        blackhole.consume(fresh)
    }

    @Benchmark
    fun insertAllGrowing(blackhole: Blackhole) {
        val fresh = IntIntMap()
        for (key in keys) {
            fresh.put(key, key)
        }
        blackhole.consume(fresh)
    }

    private companion object {

        /** The JDK default load factor; pre-sizes the boxed map in its own units. */
        const val JDK_LOAD_FACTOR = 0.75
    }
}
