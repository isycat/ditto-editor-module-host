package toolkit.ui.model

import toolkit.text.inSentence
import toolkit.text.listed
import toolkit.text.loc

/** One undoable action, named as the Edit menu shows it: "Set albedo colour". */
interface Edit : HistoryStep {
    override val name: String

    /** Does, or redoes, the action. */
    fun apply()

    /** Undoes the action, restoring exactly the state before [apply]. */
    fun revert()

    /**
     * Whether it changes the document whose history holds it: false for a step that stands in one document's history
     * for a change made to another, tied to it ([SharedStep]) so that it undoes from either, which leaves this
     * document as it was saved.
     */
    val changesDocument: Boolean get() = true

    /**
     * Whether doing it leaves everything as it was, as a drag taken back by Escape, whose last step puts the first value
     * back. A gesture that ends so leaves no step ([UndoStack.endGesture]).
     */
    val changesNothing: Boolean get() = false

    /** Whether [next] carries on this edit, such as one more tick of the same drag on the same thing. */
    fun continues(next: Edit): Boolean = false

    /**
     * Folds [next], a later step of the same gesture, into this edit, so the whole gesture undoes at once. Returns
     * whether it did; [next] has already been applied. Only edits that [continues] fold.
     */
    fun absorb(next: Edit): Boolean = false
}

/** [edit] under another name, as a group of one edit is recorded ([UndoStack.group]). */
class NamedEdit(override val name: String, val edit: Edit) : Edit by edit

/** Several edits that undo and redo as one, in order. */
class CompositeEdit(override val name: String, val edits: List<Edit>) : Edit {
    override val changesNothing: Boolean get() = edits.all { it.changesNothing }

    /** Applies each in turn; where one fails, those applied before it are taken back, and the failure goes on. */
    override fun apply() {
        for ((i, edit) in edits.withIndex()) {
            try {
                edit.apply()
            } catch (failure: Throwable) {
                for (k in i - 1 downTo 0) runCatching { edits[k].revert() }.exceptionOrNull()?.let(failure::addSuppressed)
                throw failure
            }
        }
    }
    override fun revert() = edits.asReversed().forEach { it.revert() }

    /**
     * A group carries on another when each of its edits carries on the matching one, as a drag over several things; or
     * a group of one edit that carries on this group's last, as moving a corner just made carries on its making.
     */
    override fun continues(next: Edit): Boolean = next is CompositeEdit && (matches(next) || carriesOnLast(next))

    private fun matches(next: CompositeEdit) =
        next.name == name && next.edits.size == edits.size && edits.zip(next.edits).all { (a, b) -> a.continues(b) }

    private fun carriesOnLast(next: CompositeEdit) = next.edits.size == 1 && edits.lastOrNull()?.continues(next.edits[0]) == true

    override fun absorb(next: Edit): Boolean {
        if (next !is CompositeEdit) return false
        when {
            matches(next) -> edits.zip(next.edits).forEach { (a, b) -> a.absorb(b) }
            carriesOnLast(next) -> edits.last().absorb(next.edits[0])
            else -> return false
        }
        return true
    }
}

/**
 * Undo and redo for one document, with every action named. Edits within one gesture (a drag, typing into a field)
 * fold into one step. The stack knows whether the document matches what was last saved, through any mix of undo,
 * redo and new edits.
 */
class UndoStack(private val limit: Int = 1000) : DocumentHistory {
    private val done = ArrayDeque<Edit>()
    private val undone = ArrayDeque<Edit>()

    /** How many edits were done when the document was saved; -1 once that state can no longer be reached. */
    private var savedDepth = 0

    /** The top edit may absorb the next one only while the gesture that made it is still going. */
    private var gesture = 0
    private var gestureOpen = false
    private var gestureStart = 0
    private var topGesture = -1

    private var group: MutableList<Edit>? = null

    /** Called after every change to the stack, so views can refresh. */
    var onChange: () -> Unit = {}

    override val canUndo: Boolean get() = done.isNotEmpty()
    override val canRedo: Boolean get() = undone.isNotEmpty()

    /** The edits done, oldest first; and those undone that redo would bring back, the next one first. */
    override val history: List<Edit> get() = done.toList()
    override val future: List<Edit> get() = undone.reversed()

    /** How many edits were done when the document was last saved, or -1 once that state can no longer be reached. */
    override val savedAt: Int get() = savedDepth

    /** Undoes or redoes until [depth] edits are done, as clicking a step in the history does. */
    override fun jumpTo(depth: Int) {
        // A step shared with another document that has edits after it stops the jump there, as its undo says.
        while (done.size > depth && done.isNotEmpty()) undo() ?: return
        while (done.size < depth && undone.isNotEmpty()) redo() ?: return
    }

    /** The edit undo would revert, or null. */
    override val nextUndo: Edit? get() = done.lastOrNull()

    /** The edit redo would apply, or null. */
    override val nextRedo: Edit? get() = undone.lastOrNull()

    /** "Undo set albedo colour", or "Undo" when there is nothing to undo. */
    override val undoLabel: String get() = nextUndo?.let { "Undo {edit}".loc("edit" to inSentence(it.name)) } ?: "Undo".loc
    override val redoLabel: String get() = nextRedo?.let { "Redo {edit}".loc("edit" to inSentence(it.name)) } ?: "Redo".loc

    /**
     * Whether the document differs from what was last saved: an edit that changes it ([Edit.changesDocument]) done
     * since the save, or undone back past it.
     */
    val isDirty: Boolean get() = when {
        savedDepth < 0 -> true
        savedDepth <= done.size -> (savedDepth until done.size).any { done[it].changesDocument }
        // Those undone back past the save are the next to redo, the last of [undone] first.
        else -> (1..savedDepth - done.size).any { undone[undone.size - it].changesDocument }
    }

    /** Applies [edit] and records it. */
    fun perform(edit: Edit) {
        edit.apply()
        record(edit)
    }

    /** Records [edit], which its caller already applied, such as a gizmo that moves objects live while dragging. */
    fun record(edit: Edit) {
        group?.let {
            it += edit
            return
        }
        val top = done.lastOrNull()
        if (top != null && topGesture == gesture && gestureOpen && done.size != savedDepth && top.absorb(edit)) {
            changed()
            return
        }
        push(edit)
    }

    /**
     * The gesture going on, null for none. One of several that make gestures here (a program and the text editor in it)
     * keeps its own as it begins it, and ends that one alone ([endGesture], [cancelGesture]): another may have begun since.
     */
    val openGesture: Int? get() = if (gestureOpen) gesture else null

    /** Starts a gesture: edits until [endGesture] fold into one undo step where they can. One still open is over by it. */
    fun beginGesture() {
        gesture++
        gestureOpen = true
        gestureStart = done.size
    }

    /** Ends the gesture. Of its steps, the last ones that change nothing ([Edit.changesNothing]) are left out of the history. */
    fun endGesture() {
        if (!gestureOpen) return
        gestureOpen = false
        val before = done.size
        while (done.size > gestureStart && done.last().changesNothing) {
            done.removeLast()
            // Saved with that step or without it is the same document.
            if (savedDepth > done.size) savedDepth = done.size
        }
        if (done.size == before) return
        topGesture = -1
        changed()
    }

    /** Ends the gesture [own] ([openGesture] as it began), as [endGesture] does; false, nothing changed, where that one is over. */
    fun endGesture(own: Int?): Boolean {
        if (own == null || own != openGesture) return false
        endGesture()
        return true
    }

    /** Abandons the gesture, as Escape does mid-drag: its edits are reverted and leave nothing to redo. */
    fun cancelGesture() {
        if (!gestureOpen) return
        gestureOpen = false
        while (done.size > gestureStart) done.removeLast().revert()
        topGesture = -1
        changed()
    }

    /** Abandons the gesture [own] ([openGesture] as it began), as [cancelGesture] does; false, nothing changed, where that one is over. */
    fun cancelGesture(own: Int?): Boolean {
        if (own == null || own != openGesture) return false
        cancelGesture()
        return true
    }

    /**
     * Runs [block], recording every edit it performs as one step named [name]; nothing is recorded if it performs
     * none. If [block] fails, its edits are reverted and nothing is recorded.
     */
    fun <T> group(name: String, block: () -> T): T {
        check(group == null) { "groups do not nest" }
        val edits = ArrayList<Edit>()
        group = edits
        val result = try {
            block()
        } catch (failure: Throwable) {
            group = null
            edits.asReversed().forEach { it.revert() }
            throw failure
        }
        group = null
        when (edits.size) {
            0 -> Unit
            1 -> record(NamedEdit(name, edits.single()))
            else -> record(CompositeEdit(name, edits))
        }
        return result
    }

    /**
     * Undoes the last edit; one that is part of an operation across documents ([SharedStep]) undoes in each of them
     * together, or, where another of them has edits after it, nowhere ([SharedStep.undo] says why). The edit undone, or
     * null.
     */
    override fun undo(): Edit? {
        check(group == null) { "cannot undo inside a group" }
        (done.lastOrNull() as? SharedStep.Part)?.let { part -> return part.step.takeIf { it.undo() }?.let { part } }
        return undoTop()
    }

    /** Undoes the last edit here alone, a shared step's part included. */
    internal fun undoTop(): Edit? {
        val edit = done.removeLastOrNull() ?: return null
        edit.revert()
        undone.addLast(edit)
        topGesture = -1
        changed()
        return edit
    }

    /** Redoes the edit undone last; one of a [SharedStep] redoes in each of its documents together, as [undo] undoes it. */
    override fun redo(): Edit? {
        check(group == null) { "cannot redo inside a group" }
        (undone.lastOrNull() as? SharedStep.Part)?.let { part -> return part.step.takeIf { it.redo() }?.let { part } }
        return redoTop()
    }

    /** Redoes the edit undone last here alone. */
    internal fun redoTop(): Edit? {
        val edit = undone.removeLastOrNull() ?: return null
        edit.apply()
        done.addLast(edit)
        topGesture = -1
        changed()
        return edit
    }

    /** Marks the current state as saved; the next edit starts a new step even within a gesture. */
    fun markSaved() {
        savedDepth = done.size
        topGesture = -1
        changed()
    }

    /** Marks the document as differing from what was saved however far it is undone, as after restoring kept work. */
    fun markUnsaved() {
        savedDepth = -1
        changed()
    }

    /** Forgets every edit, as when a document is reloaded from disk. */
    fun clear() {
        done.clear()
        undone.clear()
        savedDepth = 0
        topGesture = -1
        changed()
    }

    /**
     * Makes the edit done here that [part] names part of an operation across documents, in its place: the same change,
     * undone and redone with the others ([SharedStep]). False where it is not among those done here.
     */
    internal fun share(part: SharedStep.Part): Boolean {
        val at = done.indexOfLast { it === part.edit }
        if (at < 0) return false
        done[at] = part
        // What is typed next starts a step of its own: it is no part of the operation.
        if (at == done.lastIndex) topGesture = -1
        changed()
        return true
    }

    /**
     * Folds the edits done since there were [from] into one step named [name], as an operation typed a key at a time
     * (a rename as its name is typed) undoes at once; false, nothing changed, where fewer than [from] are done now.
     */
    fun fold(from: Int, name: String): Boolean {
        check(group == null) { "cannot fold inside a group" }
        if (from < 0 || from > done.size) return false
        if (done.size - from <= 1) {
            if (done.size - from == 1) done[done.lastIndex] = NamedEdit(name, done.last())
            return true
        }
        val edits = ArrayList<Edit>()
        while (done.size > from) edits.add(0, done.removeLast())
        if (savedDepth > from && savedDepth < from + edits.size) savedDepth = -1
        else if (savedDepth >= from + edits.size) savedDepth -= edits.size - 1
        done.addLast(CompositeEdit(name, edits))
        topGesture = -1
        changed()
        return true
    }

    private fun push(edit: Edit) {
        // A new edit after undoing past the save makes the saved state unreachable.
        if (savedDepth > done.size) savedDepth = -1
        undone.clear()
        done.addLast(edit)
        if (done.size > limit) {
            done.removeFirst()
            savedDepth = if (savedDepth > 0) savedDepth - 1 else -1
        }
        topGesture = if (gestureOpen) gesture else -1
        changed()
    }

    private fun changed() = onChange()

}

/**
 * One operation across documents (a rename in several files, an asset moved and what names it), a step in each
 * document's own history (docs/ux-standards.md U8): undone, or redone, from any of them, in all of them at once, then
 * [said] naming the others. Where another of them has edits after it, it is undone nowhere and [said] says which, for
 * those to be undone there first. Edits that are no document's ([tie]'s loose ones, a file not open changed on disk)
 * undo and redo with it, [said] naming any that could not be.
 */
class SharedStep private constructor(
    val name: String,
    private val said: (String) -> Unit,
) {
    /** A document's part of the step, as its history holds it: [edit], in [stack], the history of the document [document]. */
    class Part internal constructor(val step: SharedStep, val stack: UndoStack?, val document: String, val edit: Edit) : Edit {
        override val name: String get() = step.name
        override val changesDocument: Boolean get() = edit.changesDocument
        override fun apply() = edit.apply()
        override fun revert() = edit.revert()
    }

    private val parts = ArrayList<Part>()

    /** The documents the step changed, in the order tied. */
    val documents: List<String> get() = parts.map { it.document }

    /** Undoes the step in every document, or, where one has edits after it, in none; whether it did. */
    internal fun undo(): Boolean {
        val later = parts.filter { it.stack != null && it.stack.nextUndo !== it }.map { it.document }
        if (later.isNotEmpty()) {
            said(
                "{documents} has changes after {edit}: undo them there first, then this undoes everywhere at once".loc(later.size, "{documents} have changes after {edit}: undo them there first, then this undoes everywhere at once", "documents" to listed(later), "edit" to inSentence(name)),
            )
            return false
        }
        val failed = ArrayList<String>()
        for (part in parts.asReversed()) {
            if (part.stack != null) part.stack.undoTop() else runCatching { part.edit.revert() }.onFailure { failed += "${part.document} (${it.message})" }
        }
        tell(undid = true, failed)
        return true
    }

    /** Redoes the step in every document, or in none, as [undo] undoes it; whether it did. */
    internal fun redo(): Boolean {
        val later = parts.filter { it.stack != null && it.stack.nextRedo !== it }.map { it.document }
        if (later.isNotEmpty()) {
            said(
                "{documents} has been edited since {edit} was undone: it can be redone no more".loc(later.size, "{documents} have been edited since {edit} was undone: it can be redone no more", "documents" to listed(later), "edit" to inSentence(name)),
            )
            return false
        }
        val failed = ArrayList<String>()
        for (part in parts) {
            if (part.stack != null) part.stack.redoTop() else runCatching { part.edit.apply() }.onFailure { failed += "${part.document} (${it.message})" }
        }
        tell(undid = false, failed)
        return true
    }

    private fun tell(undid: Boolean, failed: List<String>) {
        val edit = "edit" to inSentence(name)
        val documents = "documents" to listed(documents)
        val not = "failed" to listed(failed)
        said(
            when {
                failed.isEmpty() && undid -> "Undid {edit} in {documents}".loc(documents, edit)
                failed.isEmpty() -> "Redid {edit} in {documents}".loc(documents, edit)
                undid -> "Undid {edit} in {documents}; not in {failed}, which changed since".loc(documents, edit, not)
                else -> "Redid {edit} in {documents}; not in {failed}, which changed since".loc(documents, edit, not)
            },
        )
    }

    /** [edit], done in the history [stack] of the document [document]: by default the last done there, null for none. */
    class History(val document: String, val stack: UndoStack, val edit: Edit? = stack.nextUndo)

    companion object {
        /**
         * Ties [name]'s change in each of [histories] (an edit in a document's history) into one step, with [loose]
         * edits done already that no history holds (a document's name and its edit); [said] hears what undoing and
         * redoing it did. The step, or null where it ties fewer than two parts: a change to one document is a step of
         * its own already.
         */
        fun tie(name: String, histories: List<History>, loose: List<Pair<String, Edit>> = emptyList(), said: (String) -> Unit): SharedStep? {
            val made = histories.filter { it.edit != null }
            if (made.size + loose.size < 2) return null
            val step = SharedStep(name, said)
            for (history in made) {
                val part = Part(step, history.stack, history.document, history.edit!!)
                if (history.stack.share(part)) step.parts += part
            }
            for ((document, edit) in loose) step.parts += Part(step, null, document, edit)
            return step
        }
    }
}
