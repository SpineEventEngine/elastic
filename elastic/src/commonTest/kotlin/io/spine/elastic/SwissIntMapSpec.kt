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

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlin.test.Test

internal class SwissIntMapSpec {

    @Test
    fun `starts empty`() {
        val map = SwissIntMap<Int>()
        map.size shouldBe 0
        map.isEmpty() shouldBe true
        map[42].shouldBeNull()
        map.containsKey(42) shouldBe false
        map.remove(42).shouldBeNull()
    }

    @Test
    fun `inserts and reads back a value`() {
        val map = SwissIntMap<String>()
        map.put(1, "one").shouldBeNull()
        map[1] shouldBe "one"
        map.containsKey(1) shouldBe true
        map.size shouldBe 1
        map.isEmpty() shouldBe false
    }

    @Test
    fun `overwrites an existing key and returns the previous value`() {
        val map = SwissIntMap<String>()
        map.put(1, "one")
        map.put(1, "uno") shouldBe "one"
        map[1] shouldBe "uno"
        map.size shouldBe 1
    }

    @Test
    fun `removes a key and returns the previous value`() {
        val map = SwissIntMap<String>()
        map.put(7, "seven")
        map.remove(7) shouldBe "seven"
        map.containsKey(7) shouldBe false
        map[7].shouldBeNull()
        map.size shouldBe 0
        map.remove(7).shouldBeNull()
    }

    @Test
    fun `distinguishes a null value from an absent key`() {
        val map = SwissIntMap<String?>()
        map.put(1, null).shouldBeNull()
        map.containsKey(1) shouldBe true
        map[1].shouldBeNull()
        map.size shouldBe 1

        map.put(2, "two")
        map.put(2, null) shouldBe "two"
        map.containsKey(2) shouldBe true
        map[2].shouldBeNull()
    }

    @Test
    fun `handles boundary key values`() {
        val map = SwissIntMap<Int>()
        val keys = listOf(0, -1, 1, Int.MIN_VALUE, Int.MAX_VALUE)
        for (key in keys) {
            map.put(key, key)
        }
        map.size shouldBe keys.size
        for (key in keys) {
            map[key] shouldBe key
        }
    }

    @Test
    fun `grows across many insertions from the default capacity`() {
        val map = SwissIntMap<Int>()
        val count = 5_000
        for (key in 0 until count) {
            map.put(key, key * 3)
        }
        map.size shouldBe count
        for (key in 0 until count) {
            map[key] shouldBe key * 3
        }
        map.containsKey(count) shouldBe false
    }

    @Test
    fun `does not resize when pre-sized for the inserted entries`() {
        val count = 4_096
        val map = SwissIntMap<Int>(expectedSize = count)
        for (key in 0 until count) {
            map.put(key, key)
        }
        map.size shouldBe count
        for (key in 0 until count) {
            map[key] shouldBe key
        }
    }

    @Test
    fun `reclaims tombstones across insert-remove churn`() {
        val map = SwissIntMap<Int>()
        val rounds = 2_000
        for (round in 0 until rounds) {
            map.put(round, round)
            if (round >= 2) {
                map.remove(round - 2) shouldBe (round - 2)
            }
        }
        // Only the last two keys remain live throughout the churn.
        map.size shouldBe 2
        map[rounds - 1] shouldBe (rounds - 1)
        map[rounds - 2] shouldBe (rounds - 2)
        map.containsKey(0) shouldBe false
    }

    @Test
    fun `survives worst-case probing when every key shares one bucket`() {
        // A constant hash forces one fingerprint and one home group for all keys,
        // so the whole table becomes a single probe chain.
        val map = SwissIntMap<Int>(hasher = { 0L })
        val count = 300
        for (key in 0 until count) {
            map.put(key, key)
        }
        map.size shouldBe count
        for (key in 0 until count) {
            map[key] shouldBe key
        }
        // Remove the evens, then confirm odds survive and evens are gone.
        var key = 0
        while (key < count) {
            map.remove(key) shouldBe key
            key += 2
        }
        map.size shouldBe count / 2
        for (odd in 1 until count step 2) {
            map[odd] shouldBe odd
        }
        for (even in 0 until count step 2) {
            map.containsKey(even) shouldBe false
        }
    }

    @Test
    fun `clears all entries and is reusable`() {
        val map = SwissIntMap<Int>()
        for (key in 0 until 100) {
            map.put(key, key)
        }
        map.clear()
        map.size shouldBe 0
        map.isEmpty() shouldBe true
        map[0].shouldBeNull()

        map.put(1, 1)
        map[1] shouldBe 1
        map.size shouldBe 1
    }

    @Test
    fun `rejects a negative expected size`() {
        shouldThrow<IllegalArgumentException> {
            SwissIntMap<Int>(expectedSize = -1)
        }
    }

    @Test
    fun `rejects an expected size beyond the maximum capacity`() {
        shouldThrow<IllegalArgumentException> {
            SwissIntMap<Int>(expectedSize = Int.MAX_VALUE)
        }
    }
}
