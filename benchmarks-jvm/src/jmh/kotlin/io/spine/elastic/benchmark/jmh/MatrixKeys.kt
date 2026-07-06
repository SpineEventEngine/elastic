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

import kotlin.random.Random

/**
 * Key-set generation for the comparative matrix, shared by the `Long` and `Int`
 * benchmarks and the footprint report.
 *
 * Two distributions are provided per cell, both mandated by the project's fairness
 * gate (an adversarial/clustered set must always accompany the friendly one):
 *
 * - [DENSE] — consecutive keys `0..n-1`. The easy, cache-friendly case.
 * - [CLUSTERED] — strided keys with the low bits zeroed (`i shl k`). A
 *   distribution-sensitivity check: a map whose hash finalizer under-mixes the low
 *   bits pays for it here. It is *not* a hard-collision adversary — for `Int` keys,
 *   a set that collides in a million-entry table cannot be built without overflow,
 *   so the `Int` stride is necessarily milder than the `Long` one (documented in
 *   `docs/benchmarking.md`).
 *
 * Lookup order is always randomized with [shuffledLong] / [shuffledInt] (fixed
 * seed, identical across maps and runs), so no map is flattered by insertion-order
 * locality.
 */

/** Consecutive keys `0..n-1`. */
internal const val DENSE = "DENSE"

/** Strided keys with low bits zeroed — the distribution-sensitivity set. */
internal const val CLUSTERED = "CLUSTERED"

/** All distributions in the matrix, in reporting order. */
internal val ALL_DISTRIBUTIONS = listOf(DENSE, CLUSTERED)

/** Fixed seed so the shuffled order is identical across maps and runs. */
private const val SHUFFLE_SEED = 42L

/** Low-bit shift for the clustered `Long` set — huge headroom, no overflow at `n ≤ 2^42`. */
private const val LONG_CLUSTER_SHIFT = 21

/** Low-bit shift for the clustered `Int` set — kept small so miss keys stay positive at 1M. */
private const val INT_CLUSTER_SHIFT = 8

/** The `n` present keys for the [dist] distribution. */
internal fun longKeys(n: Int, dist: String): LongArray = when (dist) {
    DENSE -> LongArray(n) { it.toLong() }
    CLUSTERED -> LongArray(n) { it.toLong() shl LONG_CLUSTER_SHIFT }
    else -> throw IllegalArgumentException("Unknown key distribution: `$dist`.")
}

/** `n` keys guaranteed absent from [longKeys], in the same distribution. */
internal fun longMissKeys(n: Int, dist: String): LongArray = when (dist) {
    DENSE -> LongArray(n) { (n + it).toLong() }
    CLUSTERED -> LongArray(n) { (n + it).toLong() shl LONG_CLUSTER_SHIFT }
    else -> throw IllegalArgumentException("Unknown key distribution: `$dist`.")
}

/** The `n` present keys for the [dist] distribution, `Int` cell. */
internal fun intKeys(n: Int, dist: String): IntArray = when (dist) {
    DENSE -> IntArray(n) { it }
    CLUSTERED -> IntArray(n) { it shl INT_CLUSTER_SHIFT }
    else -> throw IllegalArgumentException("Unknown key distribution: `$dist`.")
}

/** `n` keys guaranteed absent from [intKeys], in the same distribution. */
internal fun intMissKeys(n: Int, dist: String): IntArray = when (dist) {
    DENSE -> IntArray(n) { n + it }
    CLUSTERED -> IntArray(n) { (n + it) shl INT_CLUSTER_SHIFT }
    else -> throw IllegalArgumentException("Unknown key distribution: `$dist`.")
}

/** A deterministically shuffled copy of [keys] (Fisher–Yates, fixed seed). */
internal fun shuffledLong(keys: LongArray): LongArray {
    val out = keys.copyOf()
    val random = Random(SHUFFLE_SEED)
    for (i in out.indices.reversed()) {
        val j = random.nextInt(i + 1)
        val tmp = out[i]
        out[i] = out[j]
        out[j] = tmp
    }
    return out
}

/** The [IntArray] twin of [shuffledLong]; same seed, same order for the same size. */
internal fun shuffledInt(keys: IntArray): IntArray {
    val out = keys.copyOf()
    val random = Random(SHUFFLE_SEED)
    for (i in out.indices.reversed()) {
        val j = random.nextInt(i + 1)
        val tmp = out[i]
        out[i] = out[j]
        out[j] = tmp
    }
    return out
}
