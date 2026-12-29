package toolkit.ui.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A drag taken back by Escape puts the first value back and leaves no step to undo (MS-ALIGN-29). */
class GestureTakenBackTest {
    private var value = 1
    private val stack = UndoStack()

    private inner class Set(private val from: Int, private var to: Int) : Edit {
        override val name = "Set width"
        override val changesNothing get() = from == to
        override fun apply() { value = to }
        override fun revert() { value = from }
        override fun absorb(next: Edit): Boolean {
            to = (next as Set).to
            return true
        }
    }

    private fun set(to: Int) = stack.perform(Set(value, to))

    @Test
    fun aDragTakenBackLeavesNoStep() {
        stack.beginGesture()
        set(2)
        set(3)
        set(1)
        assertTrue(stack.canUndo)
        stack.endGesture()
        assertFalse(stack.canUndo)
        assertFalse(stack.canRedo)
        assertFalse(stack.isDirty)
        assertEquals(1, value)
    }

    @Test
    fun oneTakenBackInAGroupLeavesNoneEither() {
        set(5)
        stack.markSaved()
        stack.beginGesture()
        stack.group("Set both") { set(6); value = 5; stack.record(Set(5, 5)) }
        stack.endGesture()
        assertEquals(2, stack.history.size, "one of its edits changed something")
        stack.beginGesture()
        stack.group("Set both") { stack.record(Set(5, 5)); stack.record(Set(5, 5)) }
        stack.endGesture()
        assertEquals(2, stack.history.size)
    }

    @Test
    fun aDragThatChangedSomethingStays() {
        stack.beginGesture()
        set(2)
        set(3)
        stack.endGesture()
        assertEquals(1, stack.history.size)
        assertTrue(stack.isDirty)
        stack.undo()
        assertEquals(1, value)
    }

    @Test
    fun savedInTheMiddleOfADragTakenBackItStaysSaved() {
        stack.beginGesture()
        set(2)
        set(1)
        stack.markSaved()
        stack.endGesture()
        assertFalse(stack.canUndo)
        assertFalse(stack.isDirty)
    }
}
