package com.isycat.editormodule.extension

/** What a document's save came to, as its module says once the save has ended (docs/ux-standards.md W9). */
sealed interface SaveOutcome {
    /** Written whole: nothing of it is unsaved now. */
    data object Saved : SaveOutcome

    /**
     * Not saved, [why] in words the person reads: a write that failed, a file another program changed that waits for a
     * choice of whose to keep, a choice of where to save that was cancelled.
     */
    data class NotSaved(val why: String) : SaveOutcome
}

/**
 * A document as the editor asks it to save, or to let its work go, as its tab closes with work unsaved (docs/ux-standards.md
 * W9): the module decides what saving means, runs it for as long as it takes and says how it ended, and decides what
 * Don't Save lets go. The editor only asks, waits, and closes the tab once the module says it is saved, or once its work
 * is let go; it knows nothing of what kind of document it is.
 */
interface DocumentSaving {
    /** What the save prompt calls it: its tab's title. */
    val title: String

    /** Whether it has work its file does not hold, which closing its tab asks about. */
    val dirty: Boolean

    /**
     * Saves it as Save asks, called on the interface's thread, and returns once the save has ended, saved or not: a module
     * whose save takes time (a bake, a choice of where, a conflict to settle) suspends until it has, the interface going
     * on meanwhile.
     */
    suspend fun saveAndWait(): SaveOutcome

    /** Don't Save: lets go of its unsaved work, as its tab is about to close. On the interface's thread. */
    fun discard()
}
