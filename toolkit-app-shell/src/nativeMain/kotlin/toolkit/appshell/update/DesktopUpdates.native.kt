package toolkit.appshell.update

import toolkit.shell.Outside
import toolkit.shell.ProgramEnd

internal actual fun personIsHere(): Boolean = Outside.allowed

internal actual fun startForPerson(command: List<String>) {
    Outside.startNow(command)?.let { throw UpdateProblem(it) }
}

internal actual fun endRun(): Nothing = ProgramEnd.now()

/** A native program's launcher sets each of its own anew. */
internal actual fun launcherVariables(): Map<String, String> = emptyMap()
