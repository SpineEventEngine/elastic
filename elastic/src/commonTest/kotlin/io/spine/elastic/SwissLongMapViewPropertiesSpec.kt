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
import io.kotest.property.Arb
import io.kotest.property.arbitrary.bind
import io.kotest.property.arbitrary.choose
import io.kotest.property.arbitrary.constant
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.long
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll
import kotlin.test.Test
import kotlinx.coroutines.test.runTest

/**
 * Differential tests of the boxed [MutableMap] view of [SwissLongMap] against a
 * `LinkedHashMap` oracle over randomized operation sequences, all driven through
 * the view — including iterator-borne removal and
 * [MutableMap.MutableEntry.setValue] on yielded entries.
 *
 * One regime is deliberately excluded from the differential: `setValue` on an
 * entry whose key was removed from the map after it was yielded. The
 * `MutableEntry` contract leaves that call undefined, so the oracle is no
 * arbiter there; the shipped behavior is pinned by the dedicated deterministic
 * test below instead.
 */
internal class SwissLongMapViewPropertiesSpec {

    private sealed interface Op {
        data class Put(val key: Long, val value: Int) : Op
        data class Remove(val key: Long) : Op
        data class Get(val key: Long) : Op
        data object Clear : Op
        data class RemoveEveryKth(val step: Int) : Op
        data class ShiftValues(val delta: Int) : Op
    }

    private fun operations(keys: Arb<Long>): Arb<Op> = Arb.choose(
        6 to Arb.bind(keys, Arb.int()) { key, value -> Op.Put(key, value) },
        2 to keys.map { Op.Remove(it) },
        2 to keys.map { Op.Get(it) },
        1 to Arb.constant(Op.Clear),
        1 to Arb.int(2..5).map { Op.RemoveEveryKth(it) },
        1 to Arb.int(-1_000..1_000).map { Op.ShiftValues(it) },
    )

    @Test
    fun `agrees with the model on a small clustered key domain`() = runTest {
        val domain = 0L..63L
        checkAll(200, Arb.list(operations(Arb.long(domain)), 0..400)) { ops ->
            val map = SwissLongMap<Int>()
            val view = map.asMutableMap()
            val model = LinkedHashMap<Long, Int>()
            for (op in ops) {
                applyAndCompare(op, view, model)
            }
            view.size shouldBe model.size
            for (key in domain) {
                view.containsKey(key) shouldBe model.containsKey(key)
                view[key] shouldBe model[key]
                map[key] shouldBe model[key]
            }
        }
    }

    @Test
    fun `agrees with the model on a wide key domain`() = runTest {
        checkAll(120, Arb.list(operations(Arb.long()), 0..600)) { ops ->
            val map = SwissLongMap<Int>()
            val view = map.asMutableMap()
            val model = LinkedHashMap<Long, Int>()
            for (op in ops) {
                applyAndCompare(op, view, model)
            }
            view.size shouldBe model.size
            for ((key, value) in model) {
                view.containsKey(key) shouldBe true
                view[key] shouldBe value
                map[key] shouldBe value
            }
        }
    }

    /**
     * Pins the regime the differential excludes: `setValue` on an entry whose
     * key was removed after it was yielded. The shipped behavior is
     * put-write-through — the mapping is resurrected, the returned "previous"
     * is the `put` result (`null`, the key being absent at that moment), and
     * the insert is structural, so the iterator fails fast on its next `next()`.
     *
     * The value type is nullable here so that the returned `null` is
     * representable at the observing call site; with a non-null value type the
     * undefined regime's `null` cannot be observed soundly (Kotlin/Native would
     * unbox it).
     */
    @Test
    fun `pins setValue behavior after the yielded key was removed`() {
        val map = SwissLongMap<Int?>()
        map.put(1L, 10)
        map.put(2L, 20)
        val iterator = map.asMutableMap().entries.iterator()
        val entry = iterator.next()
        map.remove(entry.key) shouldBe entry.value

        val previous = entry.setValue(99)
        previous.shouldBeNull()
        map[entry.key] shouldBe 99
        map.size shouldBe 2

        shouldThrow<ConcurrentModificationException> { iterator.next() }
    }

    private fun applyAndCompare(
        op: Op,
        view: MutableMap<Long, Int>,
        model: MutableMap<Long, Int>,
    ) {
        when (op) {
            is Op.Put -> view.put(op.key, op.value) shouldBe model.put(op.key, op.value)
            is Op.Remove -> view.remove(op.key) shouldBe model.remove(op.key)
            is Op.Get -> view[op.key] shouldBe model[op.key]
            Op.Clear -> {
                view.clear()
                model.clear()
            }
            is Op.RemoveEveryKth -> removeEveryKth(op.step, view, model)
            is Op.ShiftValues -> shiftValues(op.delta, view, model)
        }
        view.size shouldBe model.size
    }

    /**
     * Walks a fresh entry iterator of [view], checking every yielded entry
     * against [model] and removing every [step]-th one through the iterator,
     * mirroring each removal in the model.
     */
    private fun removeEveryKth(
        step: Int,
        view: MutableMap<Long, Int>,
        model: MutableMap<Long, Int>,
    ) {
        val iterator = view.entries.iterator()
        var index = 0
        while (iterator.hasNext()) {
            val entry = iterator.next()
            entry.value shouldBe model[entry.key]
            if (index % step == 0) {
                iterator.remove()
                model.remove(entry.key) shouldBe entry.value
            }
            index++
        }
    }

    /**
     * Walks a fresh entry iterator of [view], replacing every value via
     * `setValue` and comparing the returned previous value with the model's.
     * Overwrites of present keys are not structural, so the iterator survives.
     */
    private fun shiftValues(
        delta: Int,
        view: MutableMap<Long, Int>,
        model: MutableMap<Long, Int>,
    ) {
        val iterator = view.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val replacement = entry.value + delta
            entry.setValue(replacement) shouldBe model.put(entry.key, replacement)
            entry.value shouldBe replacement
        }
    }
}
