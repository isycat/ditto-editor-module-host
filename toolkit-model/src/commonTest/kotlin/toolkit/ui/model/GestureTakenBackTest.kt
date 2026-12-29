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

    /** A text editor's typing goes on as the program it stands in begins a drag, and the drag's first change ends the typing. */
    @Test
    fun oneEndsItsOwnGestureAlone() {
        stack.beginGesture()
        val typing = stack.openGesture
        set(2)
        stack.beginGesture()
        val drag = stack.openGesture
        assertFalse(stack.endGesture(typing), "the drag began since")
        set(3)
        assertFalse(stack.cancelGesture(typing))
        set(4)
        set(5)
        assertEquals(2, stack.history.size, "the typing, and the drag as one step")
        assertTrue(stack.cancelGesture(drag))
        assertEquals(2, value, "Escape takes the whole drag back, and leaves the typing")
        assertEquals(1, stack.history.size)
        assertEquals(null, stack.openGesture)
        assertFalse(stack.endGesture(drag), "it is over")
        assertFalse(stack.endGesture(stack.openGesture), "none is open")
    }

    @Test
    fun itsOwnStillOpenEndsAsAnyDoes() {
        stack.beginGesture()
        val own = stack.openGesture
        set(2)
        set(1)
        assertTrue(stack.endGesture(own))
        assertFalse(stack.canUndo)
    }
}
