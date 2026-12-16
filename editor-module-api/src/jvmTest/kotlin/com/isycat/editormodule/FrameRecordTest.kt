package com.isycat.editormodule

import kotlin.test.Test
import kotlin.test.assertEquals

class FrameRecordTest {
    private val ms = 1_000_000L

    private fun numbers(record: FrameRecord) = record.csv().lines().drop(1).filter { it.isNotEmpty() }.map { it.substringBefore(',').toLong() }

    @Test
    fun framesPastWhatItFirstHoldsAreAllKeptInOrder() {
        val record = FrameRecord(capacity = 5000)
        repeat(3000) { record.add(it * 4 * ms, ms, ms, 0.5, resting = false) }
        assertEquals((1L..3000L).toList(), numbers(record))
        assertEquals((1L..3000L).toList(), numbers(record.copy()))
    }

    @Test
    fun onceFullItKeepsTheNewestCapacityFrames() {
        val record = FrameRecord(capacity = 1500)
        repeat(4000) { record.add(it * 4 * ms, ms, ms, 0.5, resting = it % 2 == 0) }
        assertEquals((2501L..4000L).toList(), numbers(record))
        val last = record.csv().lines().filter { it.isNotEmpty() }.last()
        assertEquals("4000,5996.000,4.000,1.000,1.000,2.000,0.500,0", last)
    }
}
