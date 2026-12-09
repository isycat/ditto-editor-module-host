package com.isycat.editormodule.host

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.DocumentSaving
import com.isycat.editormodule.extension.SaveOutcome
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Closing a tab with work unsaved asks first, Save, Don't Save or Cancel, as closing the window does (W9), and leaves
 * what those mean to the document ([DocumentSaving]): it waits for a save however long it takes, closes the tab only once
 * the document says it saved, and has the document let its work go on Don't Save.
 */
class TabClosingTest {
    private val log = Log()
    private val closed = ArrayList<DocumentSaving>()
    private val closing = TabClosing(CoroutineScope(Dispatchers.Unconfined), log) { closed += it }

    /** A document whose save ends when [ends] is completed, with what it is completed with. */
    private class Slow(override val title: String) : DocumentSaving {
        override var dirty = true
        val ends = CompletableDeferred<SaveOutcome>()
        var saves = 0
        var discarded = false

        override suspend fun saveAndWait(): SaveOutcome {
            saves++
            return ends.await().also { if (it == SaveOutcome.Saved) dirty = false }
        }

        override fun discard() {
            discarded = true
        }
    }

    /** A document whose content the program writes ([com.isycat.editormodule.extension.DocumentModel.snapshot]), into [written]. */
    private class Written(val written: MutableMap<String, String>) : com.isycat.editormodule.extension.DocumentModel {
        override val file = toolkit.files.FilePath.of("/notes/Plan.note")
        override val title = "Plan.note"
        override var dirty = true
        override val undo: toolkit.ui.model.UndoStack? = null

        override fun snapshot() = object : com.isycat.editormodule.extension.DocumentSnapshot {
            override suspend fun write(files: toolkit.files.FileStore, file: toolkit.files.FilePath) {
                written[file.toString()] = "plan"
            }

            override fun savedAs(file: toolkit.files.FilePath) {
                dirty = false
            }
        }
    }

    @Test
    fun saveWritesTheSnapshotOfADocumentTheProgramWrites() {
        val written = HashMap<String, String>()
        val tab = Written(written)
        closing.request(tab)
        closing.save()
        assertEquals(mapOf("/notes/Plan.note" to "plan"), written)
        assertEquals(listOf<DocumentSaving>(tab), closed, "saved, it closes")
        assertTrue(log.entries.isEmpty(), log.entries.joinToString { it.message })
    }

    @Test
    fun aTabWithNothingUnsavedClosesAtOnce() {
        val tab = Slow("Clean").apply { dirty = false }
        closing.request(tab)
        assertNull(closing.asking)
        assertEquals(listOf<DocumentSaving>(tab), closed)
    }

    @Test
    fun cancelLeavesItOpenAsItWas() {
        val tab = Slow("Graph.sfx")
        closing.request(tab)
        assertSame(tab, closing.asking, "it asks first")
        assertTrue(closed.isEmpty(), "nothing closes while it asks")
        closing.cancel()
        assertNull(closing.asking)
        assertTrue(closed.isEmpty() && tab.dirty && tab.saves == 0 && !tab.discarded)
    }

    @Test
    fun aSlowSaveIsWaitedForAndTheTabClosesOnlyOnceTheDocumentSaysItSaved() {
        val tab = Slow("Graph.sfx")
        closing.request(tab)
        closing.save()
        assertSame(tab, closing.saving)
        assertTrue(closed.isEmpty(), "still saving, it stays open")
        closing.request(tab)
        assertNull(closing.asking, "asked to close again while saving, it waits for the save it has")
        tab.ends.complete(SaveOutcome.Saved)
        assertNull(closing.saving)
        assertEquals(listOf<DocumentSaving>(tab), closed)
        assertEquals(1, tab.saves)
    }

    @Test
    fun aSaveThatFailsLeavesTheTabOpenAndSaysWhy() {
        val tab = Slow("Graph.sfx")
        closing.request(tab)
        closing.save()
        tab.ends.complete(SaveOutcome.NotSaved("its file changed on disk"))
        assertTrue(closed.isEmpty(), "not saved, it stays open")
        assertTrue(tab.dirty)
        assertTrue(log.entries.any { "Graph.sfx stays open: its file changed on disk" in it.message }, log.entries.joinToString { it.message })
    }

    @Test
    fun dontSaveHasTheDocumentLetItsWorkGoThenCloses() {
        val tab = Slow("Graph.sfx")
        closing.request(tab)
        closing.discard()
        assertTrue(tab.discarded)
        assertEquals(0, tab.saves)
        assertEquals(listOf<DocumentSaving>(tab), closed)
    }
}
