package toolkit.shell

/** Windows stops a process's other threads itself before its libraries clean up. */
internal actual fun endAmongThreads(status: Int): Nothing = kotlin.system.exitProcess(status)
