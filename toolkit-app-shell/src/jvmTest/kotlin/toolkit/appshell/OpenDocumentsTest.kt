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

    /** A save takes a while, the window in use meanwhile: what is typed then is asked about too, never dropped. */
    @Test
    fun workDoneWhileSavingIsAskedAboutBeforeAnythingCloses() {
        val writing = ArrayList<() -> Unit>()
        val open = OpenDocuments(object : DocumentKind<Doc> {
            override fun title(document: Doc) = document.name
            override fun unsaved(document: Doc) = document.dirty
            override fun save(document: Doc, then: () -> Unit) {
                writing += { document.dirty = false; then() }
            }
            override fun closed(document: Doc) {
                document.closed = true
            }
        })
        val (a, b) = listOf(Doc("a", dirty = true), Doc("b")).onEach(open::show)
        var left = false
        open.whenSaved { left = true }
        open.saveAsked()
        b.dirty = true
        writing.removeFirst()()
        assertFalse(left, "b was typed in while a saved")
        assertEquals(listOf(b), open.asking?.documents)
        open.saveAsked()
        writing.removeFirst()()
        assertTrue(left)

        a.dirty = true
        open.close(a)
        open.saveAsked()
        writing.removeFirst()()
        assertTrue(a.closed)
        val kept = OpenDocuments(object : DocumentKind<Doc> {
            override fun title(document: Doc) = document.name
            override fun unsaved(document: Doc) = document.dirty
            // Saved as it stood, typed in since: unsaved still.
            override fun save(document: Doc, then: () -> Unit) = then()
            override fun closed(document: Doc) {
                document.closed = true
            }
        })
        val d = Doc("d", dirty = true).also(kept::show)
        kept.close(d)
        kept.saveAsked()
        assertFalse(d.closed, "typed in while it saved: it asks again")
        assertEquals(listOf(d), kept.asking?.documents)
        kept.discardAsked()
        assertTrue(d.closed)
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

    @Test
    fun aWindowShowsTwoSideBySideUntilASideHasNoneLeft() {
        val open = open()
        val windows = open.windows
        val (a, b, c) = listOf(Doc("a"), Doc("b"), Doc("c")).onEach(open::show)
        assertTrue(open.split(c))
        val sides = windows.splitOf(null)
        assertTrue(sides.split)
        assertSame(c, open.front, "the one split off is in use")
        assertSame(b, sides.frontOf(false), "the one beside it shows on the first side")
        assertEquals(listOf(a, b), windows.itemsIn(null, false))
        assertEquals(listOf(c), windows.itemsIn(null, true))
        assertFalse(open.split(a), "two at most")
        // What opens goes to the side in use, and turning to a tab turns to its side.
        val d = Doc("d").also(open::show)
        assertEquals(listOf(c, d), windows.itemsIn(null, true))
        open.show(a)
        assertFalse(sides.inSecond)
        assertSame(a, open.front)
        assertSame(d, sides.frontOf(true))
        // The last to leave a side takes it away, whichever it is, what is left going on as itself.
        val second = sides.secondKey
        open.close(b)
        open.moveInto(a, null, 0, second = true)
        assertFalse(sides.split)
        assertSame(second, sides.firstKey)
        assertSame(a, open.front)
        assertEquals(listOf(a, c, d), open.documentsIn(null))
        assertTrue(open.split(a))
        open.close(a)
        assertFalse(sides.split)
        assertSame(c, open.front)
        assertEquals(listOf(c, d), open.documentsIn(null))
    }

    @Test
    fun aLoneDocumentDoesNotSplitAndATornWindowSplitsOnItsOwn() {
        val open = open()
        val (a, b, c) = listOf(Doc("a"), Doc("b"), Doc("c")).onEach(open::show)
        open.tearOff(c, null)
        val torn = open.windows.windowOf(c)
        assertFalse(open.split(c))
        open.moveInto(b, torn, 0)
        assertTrue(open.split(b))
        assertTrue(open.windows.splitOf(torn).split)
        assertFalse(open.windows.splitOf(null).split)
        open.closeWindow(torn!!)
        assertEquals(listOf(a, b, c), open.documentsIn(null).sortedBy { it.name })
        assertSame(b, open.front)
    }

    @Test
    fun aSideFoldedAwayComesBackAsATabOfItIsTurnedTo() {
        val open = open()
        val (a, b) = listOf(Doc("a"), Doc("b")).onEach(open::show)
        open.split(b)
        val sides = open.windows.splitOf(null)
        open.windows.fold(null, second = true)
        assertSame(a, open.front, "the other is in use")
        assertEquals(true, sides.folded)
        open.show(b)
        assertNull(sides.folded)
        assertSame(b, open.front)
    }

    @Test
    fun whatCoversTheWindowLeavesBothSidesAsTheyWere() {
        val told = ArrayList<String?>()
        val open = OpenDocuments(object : DocumentKind<Doc> {
            override fun title(document: Doc) = document.name
            override fun unsaved(document: Doc) = false
            override fun save(document: Doc, then: () -> Unit) = then()
            override fun covers(document: Doc) = document.name == "preferences"
            override fun closed(document: Doc) = Unit
        })
        open.windows.mainFrontChanged = { told += it?.name }
        val (a, b, preferences) = listOf(Doc("a"), Doc("b"), Doc("preferences"))
        open.show(a)
        open.show(b)
        open.split(b)
        open.show(preferences)
        assertFalse(open.split(preferences))
        assertSame(b, open.windows.underIn(null))
        open.show(a)
        assertSame(b, open.windows.splitOf(null).frontOf(true), "what it covered shows as the other side comes into use")
        open.show(preferences)
        open.close(b)
        assertFalse(open.windows.splitOf(null).split, "it holds no side by itself")
        assertSame(preferences, open.front)
        assertEquals(listOf<String?>("a", "b", "preferences", "a", "preferences"), told, "each once, with nothing between")
    }

    @Test
    fun lastUseGoesOneFurtherBackUntilTheRoundEnds() {
        val open = open()
        val (a, b, c, d) = listOf("a", "b", "c", "d").map { Doc(it) }.onEach(open::show)
        open.show(b)
        // Used: b, d, c, a.
        assertTrue(open.alongUsed(1))
        assertSame(d, open.front)
        assertTrue(open.alongUsed(1))
        assertSame(c, open.front, "one further, though d has shown since")
        open.endRound()
        assertTrue(open.alongUsed(1))
        assertSame(b, open.front, "what was only passed on the way counts as no use")
        open.endRound()
        assertTrue(open.alongUsed(-1))
        assertSame(a, open.front, "the other way, the one used longest ago")
        open.close(a)
        open.close(b)
        open.close(d)
        assertFalse(open.alongUsed(1), "none but the one in front")
        assertSame(c, open.front)
    }
}
