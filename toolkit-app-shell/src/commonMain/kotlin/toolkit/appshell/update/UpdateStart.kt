package toolkit.appshell.update

import toolkit.files.FilePath

/** What a program that updates does first thing as it starts: the frame's `runEditor` does it by itself. */
expect object UpdateStart {
    /**
     * Where this run is only the running version's look at a new one ([Updates]), says that [program] (its id) of [version]
     * starts, and ends: before any window, and before anything of the person's is read or written.
     */
    fun answerTrial(program: String, version: String?)

    /** Goes back to the version before where this one, just put in place, did not start time after time: true where it did, the program then to end. */
    fun goesBack(updates: Updates, files: List<FilePath>): Boolean
}
