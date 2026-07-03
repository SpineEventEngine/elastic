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

/**
 * The single-threaded contract of the [MutableMap] view over
 * [SingleWriterSwissLongMap], plus the snapshot pins that make its weak
 * consistency deterministic without any concurrency: an iterator captures the
 * table published at its creation, so a `clear()` or a rebuild issued from the
 * same thread stands in for a concurrent writer, exactly and repeatably.
 */
internal class SingleWriterSwissLongMapViewSpec {

    /** A foreign [MutableMap.MutableEntry], for entry-equality probes. */
    private class ForeignEntry<V>(
        override val key: Long,
        override val value: V,
    ) : MutableMap.MutableEntry<Long, V> {
        override fun setValue(newValue: V): V = throw UnsupportedOperationException()
    }

    @Test
    fun `delegates reads and writes to the backing map`() {
        val map = SingleWriterSwissLongMap<String>()
        val view = map.asMutableMap()
        view.put(1L, "one").shouldBeNull()
        map[1L] shouldBe "one"
        map.put(2L, "two")
        view[2L] shouldBe "two"
        view.containsKey(2L) shouldBe true
        view.containsKey(3L) shouldBe false
        view.size shouldBe 2
        view.remove(1L) shouldBe "one"
        map.containsKey(1L) shouldBe false
        view.clear()
        map.size shouldBe 0
        view.isEmpty() shouldBe true
    }

    @Test
    fun `exposes the entries of the backing map`() {
        val map = SingleWriterSwissLongMap<String>()
        map.put(1L, "one")
        map.put(2L, "two")
        val view = map.asMutableMap()
        view.entries.associate { it.key to it.value } shouldBe mapOf(1L to "one", 2L to "two")
        view shouldBe mapOf(1L to "one", 2L to "two")
    }

    @Test
    fun `returns a fresh but equal view on every call`() {
        val map = SingleWriterSwissLongMap<String>()
        map.put(1L, "one")
        val first = map.asMutableMap()
        val second = map.asMutableMap()
        (first === second) shouldBe false
        first shouldBe second
    }

    @Test
    fun `distinguishes a stored null value from an absent key`() {
        val map = SingleWriterSwissLongMap<String?>()
        val view = map.asMutableMap()
        view.put(1L, null).shouldBeNull()
        view.containsKey(1L) shouldBe true
        view[1L].shouldBeNull()
        view.containsValue(null) shouldBe true
        view.size shouldBe 1
        val entries = view.entries.toList()
        entries.size shouldBe 1
        entries[0].key shouldBe 1L
        entries[0].value.shouldBeNull()
    }

    @Test
    fun `finds a value by scanning the current table`() {
        val map = SingleWriterSwissLongMap<String>()
        val view = map.asMutableMap()
        view.containsValue("one") shouldBe false
        map.put(1L, "one")
        map.put(2L, "two")
        view.containsValue("one") shouldBe true
        view.containsValue("three") shouldBe false
    }

    @Test
    fun `answers entry containment against the live map`() {
        val map = SingleWriterSwissLongMap<String?>()
        map.put(1L, "one")
        map.put(2L, null)
        val entries = map.asMutableMap().entries
        entries.contains(ForeignEntry<String?>(1L, "one")) shouldBe true
        entries.contains(ForeignEntry<String?>(1L, "uno")) shouldBe false
        entries.contains(ForeignEntry<String?>(2L, null)) shouldBe true
        entries.contains(ForeignEntry<String?>(3L, null)) shouldBe false
    }

    @Test
    fun `removes an entry through the entry set only on an exact match`() {
        val map = SingleWriterSwissLongMap<String?>()
        map.put(1L, "one")
        map.put(2L, null)
        val entries = map.asMutableMap().entries
        entries.remove(ForeignEntry<String?>(1L, "uno")) shouldBe false
        map.containsKey(1L) shouldBe true
        entries.remove(ForeignEntry<String?>(1L, "one")) shouldBe true
        map.containsKey(1L) shouldBe false
        entries.remove(ForeignEntry<String?>(2L, null)) shouldBe true
        map.containsKey(2L) shouldBe false
    }

    @Test
    fun `rejects direct insertion through the entry set`() {
        val map = SingleWriterSwissLongMap<String>()
        map.put(1L, "one")
        val entries = map.asMutableMap().entries
        val entry = entries.first()
        shouldThrow<UnsupportedOperationException> {
            entries.add(entry)
        }
    }

    @Test
    fun `completes iteration over the captured snapshot after a clear`() {
        val map = SingleWriterSwissLongMap<Long>()
        for (key in 1L..6L) {
            map.put(key, key * 10L)
        }
        val iterator = map.asMutableMap().entries.iterator()
        map.clear()
        // No ConcurrentModificationException: the snapshot is frozen and still
        // yields every pre-clear entry.
        val yielded = mutableMapOf<Long, Long>()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            yielded[entry.key] = entry.value
        }
        yielded shouldBe (1L..6L).associateWith { it * 10L }
        map.size shouldBe 0
    }

    @Test
    fun `completes iteration on the retired snapshot across a rebuild`() {
        val map = SingleWriterSwissLongMap<Long>()
        for (key in 1L..7L) {
            map.put(key, key)
        }
        map.currentCapacity shouldBe 8
        val iterator = map.asMutableMap().entries.iterator()
        // The 8th insert exhausts the growth budget and publishes a new table;
        // the iterator keeps walking the retired one, which holds 1..7 only.
        map.put(8L, 8L)
        map.currentCapacity shouldBe 16
        val yielded = mutableSetOf<Long>()
        while (iterator.hasNext()) {
            yielded += iterator.next().key
        }
        yielded shouldBe (1L..7L).toSet()
        map.containsKey(8L) shouldBe true
    }

    @Test
    fun `removes through the iterator from the live map`() {
        val map = SingleWriterSwissLongMap<String>()
        map.put(1L, "one")
        map.put(2L, "two")
        val iterator = map.asMutableMap().entries.iterator()
        val first = iterator.next()
        iterator.remove()
        map.containsKey(first.key) shouldBe false
        map.size shouldBe 1
        // The snapshot still yields the other entry.
        iterator.hasNext() shouldBe true
        val second = iterator.next()
        second.key shouldBe (1L + 2L - first.key)
        iterator.hasNext() shouldBe false
    }

    @Test
    fun `rejects iterator removal before an entry was returned and after one`() {
        val map = SingleWriterSwissLongMap<String>()
        map.put(1L, "one")
        val iterator = map.asMutableMap().entries.iterator()
        shouldThrow<IllegalStateException> {
            iterator.remove()
        }
        iterator.next()
        iterator.remove()
        shouldThrow<IllegalStateException> {
            iterator.remove()
        }
    }

    @Test
    fun `fails with the dedicated exception when exhausted`() {
        val map = SingleWriterSwissLongMap<String>()
        val iterator = map.asMutableMap().entries.iterator()
        iterator.hasNext() shouldBe false
        shouldThrow<NoSuchElementException> {
            iterator.next()
        }
    }

    @Test
    fun `iterator removal targets the current mapping of the last-returned key`() {
        // The stale-remove pin: `remove()` acts by key on the live map, so it
        // removes whatever mapping the key holds now — not the yielded value.
        val map = SingleWriterSwissLongMap<String>()
        map.put(1L, "v1")
        val iterator = map.asMutableMap().entries.iterator()
        val entry = iterator.next()
        entry.key shouldBe 1L
        entry.value shouldBe "v1"
        map.remove(1L)
        map.put(1L, "v2")
        iterator.remove()
        map.containsKey(1L) shouldBe false
    }

    @Test
    fun `iterator removal is a no-op when the key is already absent`() {
        val map = SingleWriterSwissLongMap<String>()
        map.put(1L, "one")
        map.put(2L, "two")
        val iterator = map.asMutableMap().entries.iterator()
        iterator.next()
        map.clear()
        iterator.remove()
        map.size shouldBe 0
    }

    @Test
    fun `may yield a key again when it is removed and re-inserted mid-traversal`() {
        // The deterministic duplicate-yield pin. A constant hasher parks the
        // first eight keys in group 0 of a table sized well past one group;
        // draining them, then removing and re-inserting a drained key, lands
        // the re-insert at a later slot (tombstones are never reused), so the
        // same iterator meets the key again — the documented at-most-once-per-
        // group bound of the weak-consistency contract.
        val map = SingleWriterSwissLongMap<Long>(expectedSize = 20, hasher = { 0L })
        map.currentCapacity shouldBe 32
        for (key in 0L..7L) {
            map.put(key, key)
        }
        val iterator = map.asMutableMap().entries.iterator()
        val drained = mutableListOf<Pair<Long, Long>>()
        repeat(8) {
            val entry = iterator.next()
            drained += entry.key to entry.value
        }
        drained.map { it.first }.toSet() shouldBe (0L..7L).toSet()

        map.remove(3L) shouldBe 3L
        map.put(3L, 33L).shouldBeNull()

        val continued = mutableListOf<Pair<Long, Long>>()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            continued += entry.key to entry.value
        }
        continued shouldBe listOf(3L to 33L)
        // Total yields never exceed the live entries plus the one duplicate.
        drained.size + continued.size shouldBe map.size + 1
    }

    @Test
    fun `writes through the map when an entry value is set`() {
        val map = SingleWriterSwissLongMap<String>()
        map.put(1L, "one")
        val entry = map.asMutableMap().entries.iterator().next()
        entry.setValue("uno") shouldBe "one"
        map[1L] shouldBe "uno"
        entry.value shouldBe "uno"
    }

    @Test
    fun `returns the intervening overwrite from setValue and not the snapshot`() {
        val map = SingleWriterSwissLongMap<String>()
        map.put(1L, "one")
        val entry = map.asMutableMap().entries.iterator().next()
        entry.value shouldBe "one"
        map.put(1L, "interim")
        // The entry's snapshot still says "one", but the write replaces the
        // map's current mapping, so that is what `setValue` must return.
        entry.setValue("final") shouldBe "interim"
        map[1L] shouldBe "final"
        entry.value shouldBe "final"
    }
}
