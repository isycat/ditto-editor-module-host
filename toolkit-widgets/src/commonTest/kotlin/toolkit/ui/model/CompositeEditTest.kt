package toolkit.ui.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Groups of edits in one gesture fold into one undo step where they carry each other on. */
class CompositeEditTest {
    private var value = 0
    private var made = false

    private inner class Make : Edit {
        override val name = "Make"
        override fun apply() { made = true }
        override fun revert() { made = false }
        override fun continues(next: Edit) = next is Move
        override fun absorb(next: Edit) = continues(next)
    }

    private inner class Move(private val from: Int, private var to: Int) : Edit {
        override val name = "Move"
        override fun apply() { value = to }
        override fun revert() { value = from }
        override fun continues(next: Edit) = next is Move
        override fun absorb(next: Edit): Boolean {
            if (next !is Move) return false
            to = next.to
            return true
        }
    }

    @Test
    fun aGroupOfOneThatCarriesOnTheLastEditFoldsIntoTheGroupThatMadeIt() {
        val undo = UndoStack()
        undo.beginGesture()
        undo.perform(CompositeEdit("Add corner", listOf(Make())))
        undo.perform(CompositeEdit("Move corner", listOf(Move(0, 3))))
        undo.endGesture()
        assertEquals("Undo add corner", undo.undoLabel)
        undo.undo()
        assertFalse(made)
        assertFalse(undo.canUndo, "making and moving are one step")
    }

    @Test
    fun groupsOfTheSameNameFoldEditByEdit() {
        val undo = UndoStack()
        undo.beginGesture()
        undo.perform(CompositeEdit("Move corner", listOf(Move(0, 1))))
        undo.perform(CompositeEdit("Move corner", listOf(Move(1, 5))))
        undo.endGesture()
        assertEquals(5, value)
        undo.undo()
        assertEquals(0, value)
        assertFalse(undo.canUndo)
    }
}
