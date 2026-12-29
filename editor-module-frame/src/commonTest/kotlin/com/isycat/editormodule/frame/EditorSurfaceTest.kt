package com.isycat.editormodule.frame

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class EditorSurfaceTest {
    @Test fun movesOnlyWhenLayoutChangesAndDetachesOnce() {
        val changes = mutableListOf<EditorBounds?>()
        val tab = Placement { changes += it }
        val first = EditorBounds(42, 0, 40, 1000, 800, 1.5f)
        val moved = first.copy(parent = 43, width = 900, density = 2f)
        tab.update(null)
        tab.update(first)
        tab.update(first.copy())
        tab.update(moved)
        tab.update(null)
        tab.update(null)
        assertEquals(listOf(first, moved, null), changes)
        assertFailsWith<IllegalArgumentException> { first.copy(parent = 0) }
        assertFailsWith<IllegalArgumentException> { first.copy(width = 0) }
    }
}
