package toolkit.ui.model

/** A step of a document's history, named as the Edit menu and the History panel show it: "Set albedo colour". */
interface HistoryStep {
    val name: String
}

/**
 * A document's history as undo, redo, their buttons and the History panel read it. [UndoStack] is one, made of [Edit]s;
 * a document that keeps its history its own way (whole states rather than edits, steps folded and dropped as its tools
 * work) is one of its own, so the program's undo and History are always the document's own.
 */
interface DocumentHistory {
    val canUndo: Boolean
    val canRedo: Boolean

    /** The steps done, oldest first; and those undone that redo would bring back, the next one first. */
    val history: List<HistoryStep>
    val future: List<HistoryStep>

    /** The step undo would undo, and the one redo would redo; null for none. */
    val nextUndo: HistoryStep? get() = history.lastOrNull()
    val nextRedo: HistoryStep? get() = future.firstOrNull()

    /** How many steps were done when the document was last saved, or -1 once that state can no longer be reached. */
    val savedAt: Int

    /** "Undo set albedo colour", or "Undo" when there is nothing to undo. */
    val undoLabel: String
    val redoLabel: String

    /** Undoes the last step; the step undone, or null where none was. */
    fun undo(): HistoryStep?

    /** Redoes the step undone last; the step redone, or null where none was. */
    fun redo(): HistoryStep?

    /** Undoes or redoes until [depth] steps are done, as clicking a step in the history does. */
    fun jumpTo(depth: Int)
}
