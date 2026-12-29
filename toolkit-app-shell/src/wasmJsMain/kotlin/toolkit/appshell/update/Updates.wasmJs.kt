package toolkit.appshell.update

import toolkit.files.FilePath

/** A page is what its server has: it is never updated. */
internal actual fun updateSystem(): UpdateSystem? = null

actual object UpdateStart {
    actual fun answerTrial(program: String, version: String?) = Unit
    actual fun goesBack(updates: Updates, files: List<FilePath>): Boolean = false
}
