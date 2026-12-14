package com.isycat.editormodule.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import toolkit.ui.Icons
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class DocumentModesTest {
    private class View(override val name: String, override val edits: Boolean) : DocumentView {
        override val icon = Icons.Eye
        override val tip = name
        val told = ArrayList<Boolean>()

        @Composable
        override fun Content(modifier: Modifier) {}

        override fun shown(shown: Boolean) {
            told += shown
        }
    }

    @Test
    fun splitShowsTheFirstViewThatOnlyShowsBesideTheSource() {
        val live = View("Live", edits = true)
        val preview = View("Preview", edits = false)
        val modes = DocumentModes(listOf(live, preview))
        assertSame(preview, modes.preview)
        modes.choose(DocumentMode.Split)
        assertSame(preview, modes.shownView)
        assertTrue(modes.sourceShown)
        modes.choose(DocumentMode.View(live))
        assertSame(live, modes.shownView)
        assertFalse(modes.sourceShown)
        assertEquals(listOf(true, false), preview.told)
        assertEquals(listOf(true), live.told)
    }

    @Test
    fun aDocumentWhoseViewsAllEditHasNoSplit() {
        val table = View("Table", edits = true)
        val modes = DocumentModes(listOf(table), DocumentMode.View(table))
        assertNull(modes.preview)
        assertSame(table, modes.shownView)
        modes.choose(DocumentMode.Source)
        assertNull(modes.shownView)
        assertEquals(listOf(false), table.told)
    }

    @Test
    fun theBarListsSourceTheViewsThatEditSplitThenTheRestUnlessTheModuleOrdersThem() {
        val live = View("Live", edits = true)
        val preview = View("Preview", edits = false)
        assertEquals(
            listOf(DocumentMode.Source, DocumentMode.View(live), DocumentMode.Split, DocumentMode.View(preview)),
            DocumentModes(listOf(live, preview)).order,
        )
        val table = View("Table", edits = true)
        val ordered = listOf(DocumentMode.View(table), DocumentMode.Source)
        assertEquals(ordered, DocumentModes(listOf(table), order = ordered).order)
        assertFailsWith<IllegalArgumentException> { DocumentModes(listOf(table), order = listOf(DocumentMode.Source)) }
    }
}
