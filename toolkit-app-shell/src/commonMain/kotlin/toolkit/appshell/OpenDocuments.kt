package toolkit.appshell

import com.isycat.compose.ditto.keepTyped
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import toolkit.ui.TabWindow
import toolkit.ui.TabWindows
import toolkit.ui.follow

/**
 * What a program's documents are to the window that holds them ([OpenDocuments]): what a tab and the save prompt call
 * one, whether it has work closing it would lose, how it is saved, and what closing it releases.
 */
interface DocumentKind<D> {
    /** What its tab and the save prompt call [document]. */
    fun title(document: D): String

    /** Whether closing [document] would lose work: changes not saved, or, where a program has them, a document never saved. */
    fun unsaved(document: D): Boolean

    /** Saves [document], asking where for one never saved; then does [then], which a save that fails or is cancelled never does. */
    fun save(document: D, then: () -> Unit)

    /** Don't Save: [document] lets go of its unsaved work, as it says that goes, before it closes. Nothing by default. */
    fun discard(document: D) {}

    /**
     * Lets [documents] finish what they have under way that would still change them (a game playing in one, whose edits
     * reach it as it stops), then does [then]: before it is decided whether any is unsaved, as they close or the program
     * quits. Never doing [then] leaves everything open. Does [then] at once by default.
     */
    fun settle(documents: List<D>, then: () -> Unit) = then()

    /** [document] is about to go, still in its window: where another than the tab beside it is to come forward in its place, this shows that one. */
    fun closing(document: D) {}

    /** Whether [document] covers the whole main window while it is in front there, both its sides where it shows two, as Preferences do. */
    fun covers(document: D): Boolean = false

    /** Whether [one] and [other], two open, are views of one and the same document: closing either loses nothing while the other is open. */
    fun sameWork(one: D, other: D): Boolean = false

    /** Releases what [document] holds, its tab gone. */
    fun closed(document: D)
}

/**
 * The documents a program's window holds, the same in every program with documents of its own, the editor's
 * apps and the IDE alike: those open as tabs, in their order, over the program's windows (the main one, and those tabs
 * were dragged out to), each with the one in [front]; closing one with work unsaved, or quitting or leaving the
 * workspace with any, asks first ([asking], [SavePrompt]), all those unsaved in one question.
 */
class OpenDocuments<D : Any>(
    private val kind: DocumentKind<D>,
    /** Whether the tab after one closing comes forward in its place, as in IntelliJ IDEA, rather than the one before it. */
    nextComesForward: Boolean = false,
) {
    /** Every document open, in its tabs' order, whichever window shows it. */
    val documents = mutableStateListOf<D>()

    /** The documents over the program's windows, each with the one in front. */
    val windows = TabWindows<D>({ documents }, nextComesForward, kind::covers) { order, document -> documents.follow(order, document) }

    /** The window in use, the one the person last turned to, whose document in front the program's commands act on; null for the main one. */
    var active: TabWindow<D>?
        get() = windows.active
        set(value) {
            windows.active = value
        }

    /** The tabs the person turned to, for Back and Forward ([goBack], [goForward]). */
    val history = TabHistory<D>()

    /** The way a step the document in front takes itself goes ([stepping]), back or forward; null outside one. */
    private var steppingBack: Boolean? = null

    /**
     * Runs [step], one the document in front takes [back] or forward itself, which may turn to another tab (a code
     * editor going back to where a jump into another file started): the tabs' [history] moves with it, and keeps no new visit.
     */
    fun stepping(back: Boolean, step: () -> Boolean): Boolean {
        steppingBack = back
        try {
            return step()
        } finally {
            steppingBack = null
        }
    }

    /** The documents by last use, the one used last first. */
    private val used = ArrayList<D>()

    /** The round by last use under way ([alongUsed]): the documents of the window in use as they stood when it began; null outside one. */
    private var round: List<D>? = null

    private fun turnedTo(document: D) {
        round = null
        uses(document)
        steppingBack?.let { history.stepped(document, it) } ?: history.visited(document)
    }

    private fun uses(document: D) {
        used.remove(document)
        used.add(0, document)
    }

    /** The document showing in the window in use ([active]), or null for none (a program's start). */
    var front: D?
        get() = windows.front
        set(value) {
            keepTyped()
            windows.front = value
            if (value != null) turnedTo(value)
        }

    /** The document showing in [window], the main one for null. */
    fun frontOf(window: TabWindow<D>?): D? = windows.frontOf(window)

    /** The documents [window] shows as tabs, the main one's for null, in their tabs' order; where it shows two side by side, the first side's before the second's. */
    fun documentsIn(window: TabWindow<D>?): List<D> = windows.itemsIn(window)

    /** Shows [document], in a tab of its own once it is new, in the window in use; one open in another window comes forward there. */
    fun show(document: D) {
        keepTyped()
        if (document !in documents) {
            documents += document
            windows.opened(document)
        }
        windows.show(document)
        turnedTo(document)
    }

    /** Moves [document] out of its window into a window of its own, opening at [at] on the screen, in use and showing it. */
    fun tearOff(document: D, at: androidx.compose.ui.unit.IntOffset?) = windows.tearOff(document, at)

    /**
     * Moves [document] into [window], the main one for null, with [index] of that window's other tabs before it, showing
     * there; the window it left shows the tab beside it, or closes, empty.
     */
    fun moveInto(document: D, window: TabWindow<D>?, index: Int) {
        if (document !in documents) return
        windows.moveInto(document, window, index)
        joinViews(window)
    }

    /** As [moveInto], to [window]'s [second] side or its first ([TabWindows.moveInto]). */
    fun moveInto(document: D, window: TabWindow<D>?, index: Int, second: Boolean) {
        if (document !in documents) return
        windows.moveInto(document, window, index, second)
        joinViews(window)
    }

    /** The other views open of the document [document] is one of ([DocumentKind.sameWork]). */
    fun otherViews(document: D): List<D> = documents.filter { it !== document && kind.sameWork(it, document) }

    /**
     * Shows [view], new, another view of [document] ([DocumentKind.sameWork]), on the other side of its window, in use
     * there, with [index] of that side's tabs before it: a second side of its own where the window shows one.
     */
    fun showBeside(document: D, view: D, index: Int = Int.MAX_VALUE) {
        keepTyped()
        documents.add(documents.indexOf(document) + 1, view)
        windows.opened(view, document)
        val window = windows.windowOf(document)
        if (windows.splitOf(window).split) windows.moveInto(view, window, index, !windows.inSecond(document)) else windows.split(view)
        turnedTo(view)
    }

    /** Leaves one view of a document on each side of [window]: the one in front there, where one is, the others closing. */
    private fun joinViews(window: TabWindow<D>?) {
        for (second in listOf(false, true)) {
            val shown = windows.splitOf(window).frontOf(second)
            val kept = ArrayList<D>()
            for (document in windows.itemsIn(window, second).sortedByDescending { it === shown }) {
                if (kept.any { kind.sameWork(it, document) }) drop(document) else kept += document
            }
        }
    }

    /** Shows [document] beside the rest of its window, on a second side of its own ([TabWindows.split]); whether it did. */
    fun split(document: D): Boolean = document in documents && windows.split(document).also { if (it) turnedTo(document) }

    /** Closes [window]: its documents go back to the main window, the one it showed showing there. */
    fun closeWindow(window: TabWindow<D>) {
        windows.close(window)
        joinViews(null)
    }

    /**
     * The tab [step] along from the one in front of the window in use, round from the last to the first and back, as
     * Ctrl+Alt+Right and Ctrl+Alt+Left bring it: from none in front, the first tab or the last. Null with no other tab to bring.
     */
    fun along(step: Int): D? {
        val shown = documentsIn(active)
        val at = front?.let(shown::indexOf)?.takeIf { it >= 0 }
        if (shown.isEmpty() || (shown.size == 1 && at != null)) return null
        return shown[((at ?: if (step > 0) -1 else 0) + step).mod(shown.size)]
    }

    /** Brings forward the tab turned to before the one in front ([history]), open still; false with none. */
    fun goBack(): Boolean = history.back()?.also(::stepsTo) != null

    /** Brings forward the tab [goBack] left; false with none. */
    fun goForward(): Boolean = history.forward()?.also(::stepsTo) != null

    /** Shows [document], where the [history] now stands: no new visit, but a use of it. */
    private fun stepsTo(document: D) {
        keepTyped()
        round = null
        uses(document)
        windows.show(document)
    }

    /** Brings forward the tab [step] along ([along]); false with no other tab to bring. */
    fun cycle(step: Int): Boolean = along(step)?.also(::show) != null

    /**
     * Brings forward the tab of the window in use that was used [step] before the one in front, as Ctrl+Tab does, or after
     * it, as Ctrl+Shift+Tab does, round from the one used longest ago to the last used and back. The order stays as it was
     * at the first step until [endRound], so that each step while Ctrl is held goes one further; what was only passed on the
     * way counts as no use. From none in front, the one used last. False with no other tab to bring.
     */
    fun alongUsed(step: Int): Boolean {
        val shown = documentsIn(active)
        val now = front
        // Another tab came forward or went by other means than a step: a new round.
        val order = round?.takeIf { it.size == shown.size && it.containsAll(shown) && (now == null || now in it) } ?: run {
            val rest = used.filter { it in shown && it !== now }
            listOfNotNull(now) + rest + shown.filter { it !== now && it !in rest }
        }
        val at = order.indexOfFirst { it === now }
        if (order.isEmpty() || (order.size == 1 && at == 0)) return false
        round = order
        keepTyped()
        windows.show(order[((if (at < 0 && step < 0) 0 else at) + step).mod(order.size)])
        return true
    }

    /** Ends the round by last use ([alongUsed]), as Ctrl is let go: the tab it came to is the one used last. */
    fun endRound() {
        if (round == null) return
        round = null
        front?.let(::turnedTo)
    }

    /** The documents with work closing them would lose, in their tabs' order. */
    val unsaved: List<D> get() = documents.filter(kind::unsaved)

    /** Whether [document] has work closing it would lose. */
    fun unsaved(document: D): Boolean = kind.unsaved(document)

    /** What [document]'s tab and the save prompt call it. */
    fun title(document: D): String = kind.title(document)

    /**
     * The documents a save prompt asks about, and what is done once each is saved or its work dropped; the window it
     * shows over, the main one for null.
     */
    class Asking<D : Any> internal constructor(
        val documents: List<D>,
        val over: TabWindow<D>?,
        val then: () -> Unit,
        /** What is done once each was saved: looks again for work unsaved, as what was typed while they saved, before [then]. */
        internal val saved: () -> Unit,
    ) {
        constructor(documents: List<D>, over: TabWindow<D>?, then: () -> Unit) : this(documents, over, then, then)
    }

    /** What the save prompt asks now, or null while none is up. */
    var asking: Asking<D>? by mutableStateOf(null)
        private set

    /** Closes [document] once it has settled ([DocumentKind.settle]), asking first where it has work unsaved. */
    fun close(document: D) {
        if (document !in documents) return
        // A key or a middle press closes it with the keyboard still in a field, whose value would go with the tab.
        keepTyped()
        // What it has under way and its work are still in its other view.
        if (otherViews(document).isNotEmpty()) return drop(document)
        kind.settle(listOf(document)) { closeSettled(document) }
    }

    /** Closes [document], settled: asks first where it is unsaved, and looks again once saved, without settling it again. */
    private fun closeSettled(document: D) {
        // Closed meanwhile, as by a second press of its close button.
        if (document !in documents) return
        if (kind.unsaved(document)) asking = Asking(listOf(document), windows.windowOf(document), then = { drop(document) }, saved = { closeSettled(document) }) else drop(document)
    }

    /** How often [whenSaved] was asked: a later ask, as a second press of Quit, takes the place of one still waiting for documents to settle. */
    private var leaving = 0

    /**
     * Does [then] (quitting, or leaving the workspace) at once where nothing open is unsaved; else once the save prompt has
     * asked about every document unsaved, in one question, and each has been saved or let go.
     */
    fun whenSaved(then: () -> Unit) = whenSaved(documents, then)

    /**
     * Does [then] (as leaving what [of] holds, where the rest stays open) at once where none of [of] is unsaved; else
     * once the save prompt has asked about those unsaved, in one question, and each has been saved or let go. Looked at
     * only once they have settled ([DocumentKind.settle]).
     */
    fun whenSaved(of: List<D>, then: () -> Unit) {
        val asked = ++leaving
        keepTyped()
        kind.settle(of.filter { it in documents }) { if (asked == leaving) whenSavedSettled(of, then) }
    }

    /** [whenSaved], [of] settled: looks again once they are saved, without settling them again. */
    private fun whenSavedSettled(of: List<D>, then: () -> Unit) {
        // Two views of one document are one to ask about.
        val unsaved = of.filter { it in documents && kind.unsaved(it) }.fold(emptyList<D>()) { asked, it -> if (asked.any { one -> kind.sameWork(one, it) }) asked else asked + it }
        if (unsaved.isEmpty()) then() else asking = Asking(unsaved, null, then, saved = { whenSavedSettled(of, then) })
    }

    /**
     * Answers [asking]: saves each of its documents in turn, then does what was asked; a save failed or cancelled stops
     * there. A save takes a while, the window in use meanwhile: work done in it since is asked about in turn, never dropped.
     */
    fun saveAsked() {
        val asked = asking ?: return
        asking = null
        fun saveFrom(index: Int) {
            if (index == asked.documents.size) return asked.saved()
            val document = asked.documents[index]
            if (document !in documents || !kind.unsaved(document)) saveFrom(index + 1) else kind.save(document) { saveFrom(index + 1) }
        }
        saveFrom(0)
    }

    /** Answers [asking]: does what was asked, its documents' unsaved work dropped. */
    fun discardAsked() {
        val asked = asking ?: return
        asking = null
        for (document in asked.documents) if (document in documents && kind.unsaved(document)) kind.discard(document)
        asked.then()
    }

    /** Answers [asking]: does nothing, every document kept open as it is. */
    fun cancelAsked() {
        asking = null
    }

    /** Closes [document] whatever it holds; the tab beside it comes forward in its place. */
    fun drop(document: D) {
        val index = documents.indexOf(document)
        if (index < 0) return
        kind.closing(document)
        windows.closing(document)
        documents.removeAt(index)
        history.closed(document)
        used.remove(document)
        round = null
        // The tab that came forward in its place is where the person now is.
        front?.let {
            uses(it)
            history.visited(it)
        }
        kind.closed(document)
    }
}

/**
 * A program's window title, the same in every program: the [program]'s name, after the [workspace] it has open
 * (a project, a directory) where it has one, so the title says which of its windows is which and never changes with the
 * document in front.
 */
fun windowTitle(program: String, workspace: String? = null): String = workspace?.let { "$it — $program" } ?: program
