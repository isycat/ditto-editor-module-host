@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.staticCFunction
import platform.posix.SIGKILL
import platform.posix.atexit
import platform.posix.getpid
import platform.posix.kill

/**
 * Linux and macOS: every process the program started is stopped as it ends (its exit), the latest first. A program that
 * fails leaves them to its single-file launcher, which stops what is left after it.
 */
actual object OwnProcesses {
    private var contained = false

    actual fun contain() {
        if (contained) return
        contained = true
        atexit(staticCFunction(::stopAll))
    }
}

/** Stops every process [own] the program started, and what they started, deepest first. */
private fun stopAll() {
    val own = ArrayList<Int>()
    fun gather(id: Int) {
        for (child in childrenOf(id)) {
            own += child
            gather(child)
        }
    }
    gather(getpid())
    for (id in own.asReversed()) kill(id, SIGKILL)
}

/** The processes [id] started that still run (its children), as the system lists them. */
internal expect fun childrenOf(id: Int): List<Int>
