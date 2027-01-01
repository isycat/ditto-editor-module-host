package com.isycat.ditto.github.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

/** A commit's age is told by the days of the place it was made in, whatever the clock of whoever reads it. */
class CommitAgeTest {
    @Test
    fun anAgeIsToldInTheWordsNearestToIt() {
        assertEquals("just now", told("2026-12-28T18:51:30+01:00"))
        assertEquals("22 min", told("2026-12-28T18:30:00+01:00"))
        assertEquals("3 h", told("2026-12-28T15:10:00+01:00"))
        assertEquals("yesterday", told("2026-12-27T23:59:00+01:00"))
        assertEquals("5 days", told("2026-12-23T08:00:00+01:00"))
        assertEquals("2026-12-01", told("2026-12-01T08:00:00+01:00"))
    }

    private fun told(iso: String): String = CommitAge.of(iso, Instant.parse("2026-12-28T17:52:00Z")).told()
}
