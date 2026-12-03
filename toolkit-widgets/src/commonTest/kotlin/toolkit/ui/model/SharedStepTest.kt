package toolkit.ui.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * An operation across documents (U8): one step in each document's history, undone and redone from any of them in all at
 * once, said naming them; refused everywhere while another has edits after it; edits no history holds going with it.
 */
class SharedStepTest {
    /** A document of one value, as a file's text. */
    private class Doc(var value: String) {
        val undo = UndoStack()
        fun set(to: String, name: String = "Edit") {
            val from = value
            undo.perform(object : Edit {
                override val name = name
                override fun apply() { value = to }
                override fun revert() { value = from }
            })
        }
    }

    private val said = ArrayList<String>()

    @Test
    fun aRenameAcrossTwoFilesUndoesFromEitherInOneStepAndRedoes() {
        val a = Doc("old")
        val b = Doc("old")
        a.set("first", "Type")
        a.set("new", "Rename old to new")
        b.set("new", "Rename old to new")
        val step = SharedStep.tie("Rename old to new", listOf(SharedStep.History("a.kt", a.undo), SharedStep.History("b.kt", b.undo))) { said += it }
        assertEquals(listOf("a.kt", "b.kt"), step?.documents)

        val undone = b.undo.undo()
        assertTrue(undone is SharedStep.Part)
        assertEquals("first" to "old", a.value to b.value, "undone in both, from b")
        assertEquals("Undid rename old to new in a.kt and b.kt", said.last())
        assertEquals("Type", a.undo.nextUndo?.name, "a's own edit before it stays")

        a.undo.redo()
        assertEquals("new" to "new", a.value to b.value, "redone in both, from a")
        assertEquals("Redid rename old to new in a.kt and b.kt", said.last())
        assertTrue(a.undo.undo() != null)
        assertEquals("old", b.value)
    }

    @Test
    fun anEditAfterItInAnotherDocumentRefusesTheUndoEverywhereAndSaysWhere() {
        val a = Doc("old")
        val b = Doc("old")
        a.set("new", "Rename")
        b.set("new", "Rename")
        SharedStep.tie("Rename", listOf(SharedStep.History("a.kt", a.undo), SharedStep.History("b.kt", b.undo))) { said += it }
        b.set("newer")
        assertNull(a.undo.undo())
        assertEquals("new" to "newer", a.value to b.value, "nothing undone anywhere")
        assertTrue("b.kt has changes after rename" in said.last(), said.last())
        a.undo.jumpTo(0)
        assertEquals("new", a.value, "a jump through it stops there")
        b.undo.undo()
        assertEquals("new", b.value, "b's own edit undoes on its own")
        a.undo.undo()
        assertEquals("old" to "old", a.value to b.value)
    }

    @Test
    fun whatIsTypedAfterItIsAStepOfItsOwnAndLooseEditsGoWithIt() {
        val a = Doc("old")
        val b = Doc("old")
        var disk = "new"
        a.set("new", "Rename")
        b.set("new", "Rename")
        val onDisk = object : Edit {
            override val name = "Rename"
            override fun apply() { disk = "new" }
            override fun revert() { disk = "old" }
        }
        SharedStep.tie("Rename", listOf(SharedStep.History("a.kt", a.undo), SharedStep.History("b.kt", b.undo)), listOf("c.kt" to onDisk)) { said += it }
        a.undo.undo()
        assertEquals(Triple("old", "old", "old"), Triple(a.value, b.value, disk))
        assertEquals("Undid rename in a.kt, b.kt and c.kt", said.last())
    }

    @Test
    fun anOperationTypedAKeyAtATimeFoldsIntoOneStepAndIsTiedThoughEditedSince() {
        val a = Doc("x")
        val b = Doc("old")
        a.set("first", "Type")
        val from = a.undo.history.size
        a.set("n"); a.set("ne"); a.set("new")
        assertTrue(a.undo.fold(from, "Rename old to new"))
        val renamed = a.undo.nextUndo
        b.set("new", "Rename old to new")
        a.set("new!", "Type")
        SharedStep.tie("Rename old to new", listOf(SharedStep.History("a.kt", a.undo, renamed), SharedStep.History("b.kt", b.undo))) { said += it }
        assertEquals(3, a.undo.history.size, "the typing is one step, the edit after it its own")
        a.undo.undo()
        assertEquals("new", a.value, "a's own last edit first")
        b.undo.undo()
        assertEquals("first" to "old", a.value to b.value, "the rename, typed a key at a time, undone in one step in both")
    }

    @Test
    fun oneDocumentAloneIsNoSharedStep() {
        val a = Doc("old")
        val b = Doc("old")
        a.set("new")
        assertNull(SharedStep.tie("Rename", listOf(SharedStep.History("a.kt", a.undo), SharedStep.History("b.kt", b.undo))) { said += it })
        assertFalse(a.undo.nextUndo is SharedStep.Part)
        assertSame(null, b.undo.nextUndo)
    }

    @Test
    fun aStepStandingForAnotherDocumentsChangeLeavesItsOwnAsSaved() {
        val code = Doc("old")
        val level = Doc("level")
        level.set("moved", "Move")
        level.undo.markSaved()
        code.set("new", "Remove Animator from every Walker")
        val marker = object : Edit {
            override val name = "Remove Animator from every Walker"
            override val changesDocument = false
            override fun apply() {}
            override fun revert() {}
        }
        level.undo.perform(marker)
        SharedStep.tie(marker.name, listOf(SharedStep.History("Walker.kt", code.undo), SharedStep.History("Sound", level.undo, marker))) { said += it }
        assertFalse(level.undo.isDirty)
        assertTrue(code.undo.isDirty)
        level.undo.undo()
        assertEquals("old", code.value)
        assertFalse(level.undo.isDirty)
        level.undo.undo()
        assertTrue(level.undo.isDirty, "the move undone past the save changes it")
        level.undo.redo()
        level.undo.redo()
        assertFalse(level.undo.isDirty)
        assertEquals("new", code.value)
    }
}
