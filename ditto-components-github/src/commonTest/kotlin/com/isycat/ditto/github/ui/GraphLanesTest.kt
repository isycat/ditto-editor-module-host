package com.isycat.ditto.github.ui

import com.isycat.ditto.github.GitCommit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The lines beside the history: one for each branch, which part and join as its commits do. */
class GraphLanesTest {
    @Test
    fun aBranchLeavesItsLineAndComesBackToIt() {
        val rows = computeGraphLanes(
            listOf(
                GitCommit("m1", "m1", listOf("b1", "f1"), "Ada", "2026-12-20T01:00:00Z", "Merge feat"),
                GitCommit("f1", "f1", listOf("base"), "Ada", "2026-12-19T02:00:00Z", "Feature edit"),
                GitCommit("b1", "b1", listOf("base"), "Ada", "2026-12-19T01:00:00Z", "Main edit"),
                GitCommit("base", "base", emptyList(), "Ada", "2026-12-18T00:00:00Z", "Initial"),
            ),
        )
        assertEquals(4, rows.size)
        assertEquals(0, rows[0].lane, "a merge starts on the first line")
        assertEquals(2, rows[0].outgoingEdges.size, "and parts into two")
        assertTrue(rows[1].lane != rows[2].lane, "commits side by side stand on lines of their own")
        assertEquals(0, rows[3].lane, "the first commit is back on the first line")
        assertTrue(rows[3].outgoingEdges.isEmpty(), "nothing goes on from it")
    }
}
