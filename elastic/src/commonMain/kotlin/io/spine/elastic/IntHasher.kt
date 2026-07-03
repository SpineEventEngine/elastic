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

package io.spine.elastic

/**
 * Computes a 64-bit hash of an `Int` key.
 *
 * The hash is deliberately 64 bits wide even though the key is 32: the maps draw
 * a 7-bit fingerprint and a group index from different regions of one wide hash,
 * so producing a `Long` lets the `Int`-keyed tables share the whole probing
 * pipeline — and its analysis — with the `Long`-keyed ones. A 32-bit hash widened
 * with zero high bits would starve large tables of index entropy instead.
 *
 * A pluggable hasher lets callers override the default mixing — for example to
 * defend against adversarial key distributions. Per-level salting (used by the
 * multi-level structures) is applied internally by each table on top of the
 * hash this function produces.
 */
public fun interface IntHasher {

    /** Returns the 64-bit hash of [key]. */
    public fun hash(key: Int): Long

    public companion object {

        /**
         * The default hasher: the MurmurHash3 64-bit finalizer ([fmix64])
         * applied to the sign-extended key.
         *
         * `Int` keys are frequently sequential (entity ids, counters); the
         * finalizer spreads such low-entropy inputs across the whole 64-bit
         * range, which an open-addressing table relies on to keep probe chains
         * short. Because widening is injective and the finalizer is a bijection,
         * distinct keys always produce distinct hashes.
         */
        public val Default: IntHasher = IntHasher { key -> fmix64(key.toLong()) }

        /**
         * A faster single-multiply Fibonacci (Knuth multiplicative) hash —
         * the sign-extended key `*` the golden-ratio constant `0x9E3779B97F4A7C15`.
         *
         * It costs one multiply versus [Default]'s two, which measurably speeds
         * lookups and inserts (the hash is a real fraction of the in-cache cost).
         * The trade-off is robustness: a single multiply does **not** avalanche the
         * low bits, so structured key sets — for example keys that are all multiples
         * of a large power of two — collapse onto few groups and lengthen probe
         * chains, exactly the case [Default] guards against. Prefer it only when keys
         * are known to be well distributed (random or sequential ids); keep [Default]
         * when the key source is untrusted.
         */
        public val Fibonacci: IntHasher = IntHasher { key -> key.toLong() * GOLDEN_RATIO }

        /**
         * The standard Fibonacci-hashing multiplier `0x9E3779B97F4A7C15`
         * (≈ `2^64 / golden ratio`, forced odd), written as a negative literal
         * because the value exceeds [Long.MAX_VALUE].
         */
        @Suppress("MagicNumber")
        private const val GOLDEN_RATIO: Long = -0x61C8864680B583EBL
    }
}
