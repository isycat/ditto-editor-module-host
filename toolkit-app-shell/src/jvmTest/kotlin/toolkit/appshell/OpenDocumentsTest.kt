package toolkit.appshell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Every program's tabs and their save prompt: closing one with work unsaved asks about it alone, quitting asks
 * once about all, Save saves each in turn and stops at one that does not save, and the tab beside one closing comes forward.
 */
class OpenDocumentsTest {
    private class Doc(val name: String, var dirty: Boolean = false, var saves: Boolean = true) {
        var closed = false
    }

    private val saved = ArrayList<String>()

    private fun open(nextComesForward: Boolean = false) = OpenDocuments(object : DocumentKind<Doc> {
        override fun title(document: Doc) = document.name
        override fun unsaved(document: Doc) = document.dirty
        override fun save(document: Doc, then: () -> Unit) {
            if (!document.saves) return
            document.dirty = false
            saved += document.name
            then()
        }
        override fun closed(document: Doc) {
            document.closed = true
        }
    }, nextComesForward)

    @Test
    fun closingOneUnsavedAsksAboutItAloneAndEachAnswerDoesWhatItSays() {
        val open = open()
        val a = Doc("a")
        val b = Doc("b", dirty = true)
        open.show(a)
        open.show(b)
        open.close(b)
        assertEquals(listOf(b), open.asking?.documents)
        open.cancelAsked()
        assertNull(open.asking)
        assertEquals(listOf(a, b), open.documents.toList(), "cancelled, it stays")
        open.close(b)
        open.discardAsked()
        assertTrue(b.closed)
        assertSame(a, open.front, "the one before it comes forward")
        open.close(a)
        assertTrue(a.closed, "nothing unsaved: it closes at once")
        assertNull(open.front)
    }

    @Test
    fun leavingAsksOnceAboutAllUnsavedAndSavesEachInTurn() {
        val open = open()
        val (a, b, c) = listOf(Doc("a", dirty = true), Doc("b"), Doc("c", dirty = true)).onEach(open::show)
        var left = false
        open.whenSaved { left = true }
        assertEquals(listOf(a, c), open.asking?.documents)
        assertEquals(listOf("a", "c"), open.asking?.documents?.map(open::title))
        open.saveAsked()
        assertEquals(listOf("a", "c"), saved)
        assertTrue(left)
        assertFalse(b.closed)
        left = false
        open.whenSaved { left = true }
        assertTrue(left, "nothing unsaved: at once, no question")
    }

    @Test
    fun leavingSomeDocumentsAsksAboutThoseUnsavedAlone() {
        val open = open()
        val (a, b, c) = listOf(Doc("a", dirty = true), Doc("b"), Doc("c", dirty = true)).onEach(open::show)
        var left = false
        open.whenSaved(listOf(a, b)) { left = true }
        assertEquals(listOf(a), open.asking?.documents, "c stays open, not asked about")
        open.discardAsked()
        assertTrue(left)
        left = false
        open.whenSaved(listOf(b)) { left = true }
        assertTrue(left, "nothing of those unsaved: at once")
        assertTrue(c.dirty)
    }

    @Test
    fun aSaveThatDoesNotHappenStopsWhatWaitsOnIt() {
        val open = open()
        val a = Doc("a", dirty = true, saves = false)
        val b = Doc("b", dirty = true)
        open.show(a)
        open.show(b)
        var left = false
        open.whenSaved { left = true }
        open.saveAsked()
        assertFalse(left, "a's save failed or was cancelled: nothing goes on")
        assertTrue(saved.isEmpty(), "and nothing after it is saved")
    }

    @Test
    fun theTabAfterOneClosingComesForwardWhereTheProgramSaysSo() {
        val open = open(nextComesForward = true)
        val (a, b, c) = listOf(Doc("a"), Doc("b"), Doc("c")).onEach(open::show)
        open.show(b)
        open.close(b)
        assertSame(c, open.front)
        assertSame(a, open.along(1), "round from the last to the first")
        assertTrue(open.cycle(-1))
        assertSame(a, open.front)
    }
}
