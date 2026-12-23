package com.isycat.editormodule

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

class FrameRecordCsvTest {
    @Test
    fun itsNumbersReadAsJavasThreeDecimalFormatWritesThem() {
        val record = FrameRecord(capacity = 64)
        val values = listOf(0L, 1L, 499L, 500L, 1_499_999L, 1_500_000L, 16_666_667L, 33_000_500L, 2_000_000_000L)
        var at = 0L
        for ((k, cpu) in values.withIndex()) {
            at += 7_654_321L * (k + 1)
            record.add(at, cpu, values[values.size - 1 - k], if (k == 2) Double.NaN else k * 0.3337, resting = k % 2 == 0)
        }
        val start = 7_654_321L
        var before = 0L
        at = 0L
        val expected = StringBuilder("frame,at ms,interval ms,cpu ms,handing to the window ms,editor between ms,gpu ms,resting\n")
        for ((k, cpu) in values.withIndex()) {
            at += 7_654_321L * (k + 1)
            val interval = if (k == 0) Double.NaN else (at - before) / 1e6
            val own = cpu / 1e6
            val hand = values[values.size - 1 - k] / 1e6
            val gpu = (if (k == 2) Double.NaN else k * 0.3337).toFloat()
            expected.append(k + 1).append(',')
            expected.append(String.format(Locale.ROOT, "%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,", (at - start) / 1e6, interval, own, hand, interval - own - hand, gpu))
            expected.append(if (k % 2 == 0) '1' else '0').append('\n')
            before = at
        }
        assertEquals(expected.toString(), record.csv())
    }

    @Test
    fun theInterfacesPartsShowOnlyWhereFramesGaveThem() {
        val plain = FrameRecord(capacity = 4)
        plain.add(1_000_000L, 0L, 0L, 0.0, resting = false)
        assertEquals("frame,at ms,interval ms,cpu ms,handing to the window ms,editor between ms,gpu ms,resting", plain.csv().lineSequence().first())

        val record = FrameRecord(capacity = 4)
        record.add(1_000_000L, 0L, 0L, 0.0, resting = false, composeNanos = 12_345_678L, layoutNanos = 2_000_499L, drawNanos = 500L)
        // One that gives none, between two that do: noughts, and the same after the record has gone round.
        record.add(2_000_000L, 0L, 0L, 0.0, resting = false)
        record.add(3_000_000L, 0L, 0L, 0.0, resting = false, composeNanos = 1_000_000L, layoutNanos = 0L, drawNanos = 3_000_000L)
        val lines = record.copy().csv().lines()
        assertEquals("frame,at ms,interval ms,cpu ms,handing to the window ms,editor between ms,gpu ms,resting,interface composing ms,interface laying out ms,interface drawing ms", lines[0])
        assertEquals(listOf("12.346,2.000,0.001", "0.000,0.000,0.000", "1.000,0.000,3.000"), lines.subList(1, 4).map { it.substringAfter(",0,") })
        repeat(4) { record.add(4_000_000L + it, 0L, 0L, 0.0, resting = false) }
        assertEquals(List(4) { "0.000,0.000,0.000" }, record.csv().lines().subList(1, 5).map { it.substringAfter(",0,") })
    }
}
