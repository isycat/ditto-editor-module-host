package toolkit.appshell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The tabs turned to step back and forward as a browser's pages do, and a tab closed is never stepped to. */
class TabHistoryTest {
    @Test
    fun backAndForwardStepThroughTheTabsTurnedToAndANewTurnForgetsThoseAhead() {
        val history = TabHistory<String>()
        for (tab in listOf("a", "b", "c")) history.visited(tab)
        assertEquals("b", history.back())
        assertEquals("a", history.back())
        assertNull(history.back(), "nothing before the first")
        assertEquals("b", history.forward())
        history.visited("d")
        assertNull(history.forward(), "turning to another tab forgets c")
        assertEquals("b", history.back())
    }

    @Test
    fun aTabClosedLeavesTheHistoryAndTheVisitsBesideItBecomeOne() {
        val history = TabHistory<String>()
        for (tab in listOf("a", "b", "a", "c")) history.visited(tab)
        history.closed("b")
        assertEquals("a", history.back())
        assertNull(history.back(), "a, b, a is one visit to a once b is closed")
        history.closed("c")
        assertNull(history.forward(), "c was closed: nothing ahead")
    }

    @Test
    fun aStepTheTabInFrontTookItselfMovesThroughTheVisits() {
        val history = TabHistory<String>()
        for (tab in listOf("a", "b", "c")) history.visited(tab)
        history.stepped("b", back = true)
        assertEquals("a", history.back(), "on from b, not back to c")
        history.stepped("c", back = false)
        assertNull(history.forward())
        history.stepped("d", back = true)
        assertEquals("c", history.back(), "d was never visited: a new visit")
    }
}

/** A selection's history steps over what was deleted and keeps nothing chosen by stepping. */
class SelectionHistoryTest {
    @Test
    fun backPassesOverWhatNoLongerExistsAndSteppingChoosesNothingNew() {
        val there = mutableSetOf("cube", "sphere", "cone")
        var selected = ""
        lateinit var history: toolkit.ui.SelectionHistory<String>
        history = toolkit.ui.SelectionHistory(exists = { it in there }) { selected = it; history.chosen(it) }
        for (s in listOf("cube", "sphere", "cone")) history.chosen(s)
        there -= "sphere"
        kotlin.test.assertTrue(history.back())
        assertEquals("cube", selected, "past the deleted sphere")
        kotlin.test.assertFalse(history.back())
        kotlin.test.assertTrue(history.forward())
        assertEquals("cone", selected, "stepping kept nothing new: cone is still ahead")
    }
}
