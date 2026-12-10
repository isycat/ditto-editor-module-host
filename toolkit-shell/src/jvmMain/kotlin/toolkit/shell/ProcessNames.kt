package toolkit.shell

/**
 * Names a process holds for as long as it runs, which the system drops with it however it ends (a crash or a hard kill
 * included), so nothing is left behind to clean up; and the names this person's processes hold now. Each system keeps
 * such names its own way: Windows a named pipe (`\\.\pipe\<name>`), Linux an abstract Unix socket (`@<name>` in
 * /proc/net/unix), macOS, which has neither, a thread's name (read through libproc for this user's processes). A name
 * is at most [MAX_LENGTH] of `A-Z a-z 0-9 . _ -`: the most macOS keeps of a thread's name.
 */
object ProcessNames {
    const val MAX_LENGTH = 63

    private val os = System.getProperty("os.name").orEmpty()

    /** Holds [name] until the returned handle closes or the process ends. Make it unique (a process id in it): macOS allows two alike. */
    fun publish(name: String): AutoCloseable {
        require(name.length in 1..MAX_LENGTH && name.all { it.isLetterOrDigit() && it.code < 128 || it in "._-" }) { "not a process name: $name" }
        return when {
            os.startsWith("Windows") -> WindowsNames.publish(name)
            os.startsWith("Mac") -> MacNames.publish(name)
            else -> LinuxNames.publish(name)
        }
    }

    /** The names starting with [prefix] that processes hold now; on Linux and Windows any user's, on macOS this user's. */
    fun named(prefix: String): List<String> = when {
        os.startsWith("Windows") -> WindowsNames.named(prefix)
        os.startsWith("Mac") -> MacNames.named(prefix)
        else -> LinuxNames.named(prefix)
    }
}
