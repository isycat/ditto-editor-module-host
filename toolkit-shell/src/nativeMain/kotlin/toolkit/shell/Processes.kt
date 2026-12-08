package toolkit.shell

/**
 * The system's processes, by id: this one's, and when one started, which tells a process from a later one the system
 * gave the same id. One implementation per system: /proc on Linux, the kernel's process table on macOS, the process's
 * times on Windows.
 */
expect object Processes {
    /** This process's id. */
    val own: Long

    /** When process [id] started, in the system's own count (comparable only with another answer of this call); null where no process has it. */
    fun started(id: Long): String?
}
