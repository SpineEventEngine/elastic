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

import io.kotest.matchers.shouldBe
import kotlin.test.Test

internal class IntHasherSpec {

    @Test
    fun `maps zero to zero`() {
        IntHasher.Default.hash(0) shouldBe 0L
    }

    @Test
    fun `matches the reference MurmurHash3 finalizer over the widened key`() {
        IntHasher.Default.hash(1) shouldBe -5451962507482445012L
        IntHasher.Default.hash(2) shouldBe 4233148493373801447L
        IntHasher.Default.hash(-1) shouldBe 7256831767414464289L
    }

    @Test
    fun `widens with sign extension rather than zero extension`() {
        // `-1` must hash as the 64-bit `-1L`, never as `0xFFFFFFFFL`.
        IntHasher.Default.hash(-1) shouldBe fmix64(-1L)
        IntHasher.Default.hash(Int.MIN_VALUE) shouldBe fmix64(Int.MIN_VALUE.toLong())
    }

    @Test
    fun `agrees with the Long default hasher on the shared value range`() {
        val keys = listOf(0, 1, 2, -1, Int.MAX_VALUE, Int.MIN_VALUE, 12_345)
        for (key in keys) {
            IntHasher.Default.hash(key) shouldBe LongHasher.Default.hash(key.toLong())
        }
    }

    @Test
    fun `avalanches sequential keys to distinct hashes`() {
        val hashes = HashSet<Long>()
        for (key in 0 until 10_000) {
            hashes.add(IntHasher.Default.hash(key))
        }
        hashes.size shouldBe 10_000
    }

    @Test
    fun `multiplies by the golden ratio in the Fibonacci hasher`() {
        IntHasher.Fibonacci.hash(0) shouldBe 0L
        IntHasher.Fibonacci.hash(1) shouldBe -7046029254386353131L
    }

    @Test
    fun `spreads sequential keys distinctly through the Fibonacci hasher`() {
        val hashes = HashSet<Long>()
        for (key in 0 until 10_000) {
            hashes.add(IntHasher.Fibonacci.hash(key))
        }
        hashes.size shouldBe 10_000
    }
}
