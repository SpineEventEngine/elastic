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
import org.agrona.collections.Hashing
import org.agrona.collections.Int2IntHashMap
import org.agrona.collections.Long2LongHashMap

/**
 * Adapters that present each benchmarked primitive map — ours, the boxed standard
 * library, and the four reference-ceiling competitors — behind one monomorphic
 * interface, so a JMH `@Param impl` can select between them without polluting the
 * call site's type profile (each `impl` value runs in its own fork).
 *
 * ### The comparison is primitive-vs-primitive, each map in its own units
 *
 * Every adapter is pre-sized for the same target entry count `n`, but **in the
 * map's own capacity units** (the Phase 1 fairness rule): our maps take an
 * expected-entry hint; `HashMap` is pre-sized at its 0.75 load; the primitive
 * competitors take their own expected-element or initial-capacity arguments. No
 * map is forced onto another's load factor — each runs at its natural operating
 * point. The boxed `HashMap` is the *baseline the project commits to beating*;
 * the four primitive competitors are a *reference ceiling* (fastutil/HPPC are
 * co-fastest among the classic open-addressing libraries), never a success gate.
 *
 * ### Absent-key conventions differ, and that is fine here
 *
 * `get` on a missing key returns each map's own "absent" marker — 0 for ours,
 * fastutil (default return value), HPPC, and Eclipse; the configured
 * `missingValue` for Agrona; `null`→0 for the boxed map. Lookup-miss benchmarks
 * only consume the returned primitive through a sink, so the differing sentinels
 * are immaterial to what is measured (the probe cost of proving absence).
 */

/** Selects our [LongLongMap] / [IntIntMap]. */
internal const val OURS = "OURS"

/** Selects the boxed `HashMap` baseline — the standard library, the bar to beat. */
internal const val HASH_MAP = "HASH_MAP"

/** Selects fastutil's `*2*OpenHashMap`. */
internal const val FASTUTIL = "FASTUTIL"

/** Selects HPPC's `**HashMap`. */
internal const val HPPC = "HPPC"

/** Selects Eclipse Collections' primitive `**HashMap`. */
internal const val ECLIPSE = "ECLIPSE"

/** Selects Agrona's `*2*HashMap`. */
internal const val AGRONA = "AGRONA"

/** All implementations in the matrix, in reporting order (ours first, baseline second). */
internal val ALL_IMPLS = listOf(OURS, HASH_MAP, FASTUTIL, HPPC, ECLIPSE, AGRONA)

/** The JDK default load factor; pre-sizes the boxed map in its own units. */
private const val JDK_LOAD_FACTOR = 0.75

/**
 * Agrona reserves one value as the "absent" sentinel; it can never be stored. All
 * benchmark values are non-negative (a key, or a shifted key), so the extreme
 * negative sentinels are always outside the value domain.
 */
private const val AGRONA_MISSING_LONG = Long.MIN_VALUE
private const val AGRONA_MISSING_INT = Int.MIN_VALUE

/**
 * Agrona's map constructors take a raw **slot capacity**, not an expected-entry count
 * (unlike the other five maps here), and resize once `size` exceeds
 * `capacity · loadFactor`. To hold [expectedSize] entries at Agrona's default load
 * without a hidden resize, the slot count must be `expectedSize / loadFactor` — the
 * same in-its-own-units pre-sizing the boxed `HashMap` gets. Sizing Agrona by
 * `expectedSize` directly would force a rehash mid-`insertPresized` and measure its
 * footprint at half occupancy.
 */
internal fun agronaSlots(expectedSize: Int): Int =
    (expectedSize / Hashing.DEFAULT_LOAD_FACTOR).toInt() + 1

/**
 * A `Long`→`Long` map seen through the operations the matrix measures. `iterate`
 * is intentionally absent: our primitive-value maps expose no non-boxing
 * traversal (a lean-surface choice, DP-10), so a fair head-to-head cannot include
 * it — the matrix compares lookup, insert, and churn.
 */
internal interface LongLongCell {
    fun put(key: Long, value: Long)
    fun get(key: Long): Long
    fun remove(key: Long)
    fun size(): Int
}

/** The `Int`→`Int` twin of [LongLongCell]. */
internal interface IntIntCell {
    fun put(key: Int, value: Int)
    fun get(key: Int): Int
    fun remove(key: Int)
    fun size(): Int
}

/**
 * Creates the `Long`→`Long` adapter selected by [impl], pre-sized for [expectedSize]
 * entries in the map's own units. Passing `expectedSize <= 0` builds a
 * default-capacity map — the growing-insert case.
 */
@Suppress("MagicNumber") // Fastutil/Agrona load-factor presets are named at the call site.
internal fun createLongLong(impl: String, expectedSize: Int): LongLongCell {
    val presized = expectedSize > 0
    return when (impl) {
        OURS -> object : LongLongCell {
            private val map = if (presized) LongLongMap(expectedSize) else LongLongMap()
            override fun put(key: Long, value: Long) { map.put(key, value) }
            override fun get(key: Long): Long = map[key]
            override fun remove(key: Long) { map.remove(key) }
            override fun size(): Int = map.size
        }
        HASH_MAP -> object : LongLongCell {
            private val map =
                if (presized) HashMap<Long, Long>((expectedSize / JDK_LOAD_FACTOR).toInt() + 1)
                else HashMap()
            override fun put(key: Long, value: Long) { map[key] = value }
            override fun get(key: Long): Long = map[key] ?: 0L
            override fun remove(key: Long) { map.remove(key) }
            override fun size(): Int = map.size
        }
        FASTUTIL -> object : LongLongCell {
            private val map =
                if (presized) Long2LongOpenHashMap(expectedSize) else Long2LongOpenHashMap()
            override fun put(key: Long, value: Long) { map.put(key, value) }
            override fun get(key: Long): Long = map.get(key)
            override fun remove(key: Long) { map.remove(key) }
            override fun size(): Int = map.size
        }
        HPPC -> object : LongLongCell {
            private val map =
                if (presized) com.carrotsearch.hppc.LongLongHashMap(expectedSize)
                else com.carrotsearch.hppc.LongLongHashMap()
            override fun put(key: Long, value: Long) { map.put(key, value) }
            override fun get(key: Long): Long = map.get(key)
            override fun remove(key: Long) { map.remove(key) }
            override fun size(): Int = map.size()
        }
        ECLIPSE -> object : LongLongCell {
            private val map =
                if (presized)
                    org.eclipse.collections.impl.map.mutable.primitive.LongLongHashMap(expectedSize)
                else org.eclipse.collections.impl.map.mutable.primitive.LongLongHashMap()
            override fun put(key: Long, value: Long) { map.put(key, value) }
            override fun get(key: Long): Long = map.get(key)
            override fun remove(key: Long) { map.removeKey(key) }
            override fun size(): Int = map.size()
        }
        AGRONA -> object : LongLongCell {
            private val map =
                if (presized)
                    Long2LongHashMap(
                        agronaSlots(expectedSize), Hashing.DEFAULT_LOAD_FACTOR, AGRONA_MISSING_LONG,
                    )
                else Long2LongHashMap(AGRONA_MISSING_LONG)
            override fun put(key: Long, value: Long) { map.put(key, value) }
            override fun get(key: Long): Long = map.get(key)
            override fun remove(key: Long) { map.remove(key) }
            // Agrona's maps implement `java.util.Map`, so `size` is a Kotlin property.
            override fun size(): Int = map.size
        }
        else -> throw IllegalArgumentException("Unknown map implementation: `$impl`.")
    }
}

/**
 * Creates the `Int`→`Int` adapter selected by [impl], pre-sized for [expectedSize]
 * entries in the map's own units. Passing `expectedSize <= 0` builds a
 * default-capacity map — the growing-insert case.
 */
@Suppress("MagicNumber")
internal fun createIntInt(impl: String, expectedSize: Int): IntIntCell {
    val presized = expectedSize > 0
    return when (impl) {
        OURS -> object : IntIntCell {
            private val map = if (presized) IntIntMap(expectedSize) else IntIntMap()
            override fun put(key: Int, value: Int) { map.put(key, value) }
            override fun get(key: Int): Int = map[key]
            override fun remove(key: Int) { map.remove(key) }
            override fun size(): Int = map.size
        }
        HASH_MAP -> object : IntIntCell {
            private val map =
                if (presized) HashMap<Int, Int>((expectedSize / JDK_LOAD_FACTOR).toInt() + 1)
                else HashMap()
            override fun put(key: Int, value: Int) { map[key] = value }
            override fun get(key: Int): Int = map[key] ?: 0
            override fun remove(key: Int) { map.remove(key) }
            override fun size(): Int = map.size
        }
        FASTUTIL -> object : IntIntCell {
            private val map =
                if (presized) Int2IntOpenHashMap(expectedSize) else Int2IntOpenHashMap()
            override fun put(key: Int, value: Int) { map.put(key, value) }
            override fun get(key: Int): Int = map.get(key)
            override fun remove(key: Int) { map.remove(key) }
            override fun size(): Int = map.size
        }
        HPPC -> object : IntIntCell {
            private val map =
                if (presized) com.carrotsearch.hppc.IntIntHashMap(expectedSize)
                else com.carrotsearch.hppc.IntIntHashMap()
            override fun put(key: Int, value: Int) { map.put(key, value) }
            override fun get(key: Int): Int = map.get(key)
            override fun remove(key: Int) { map.remove(key) }
            override fun size(): Int = map.size()
        }
        ECLIPSE -> object : IntIntCell {
            private val map =
                if (presized)
                    org.eclipse.collections.impl.map.mutable.primitive.IntIntHashMap(expectedSize)
                else org.eclipse.collections.impl.map.mutable.primitive.IntIntHashMap()
            override fun put(key: Int, value: Int) { map.put(key, value) }
            override fun get(key: Int): Int = map.get(key)
            override fun remove(key: Int) { map.removeKey(key) }
            override fun size(): Int = map.size()
        }
        AGRONA -> object : IntIntCell {
            private val map =
                if (presized)
                    Int2IntHashMap(
                        agronaSlots(expectedSize), Hashing.DEFAULT_LOAD_FACTOR, AGRONA_MISSING_INT,
                    )
                else Int2IntHashMap(AGRONA_MISSING_INT)
            override fun put(key: Int, value: Int) { map.put(key, value) }
            override fun get(key: Int): Int = map.get(key)
            override fun remove(key: Int) { map.remove(key) }
            // Agrona's maps implement `java.util.Map`, so `size` is a Kotlin property.
            override fun size(): Int = map.size
        }
        else -> throw IllegalArgumentException("Unknown map implementation: `$impl`.")
    }
}
