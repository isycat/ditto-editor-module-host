package toolkit.shell

import kotlin.concurrent.AtomicInt

/**
 * The splash a native program's launcher (toolkit-single-native) shows the moment the person starts it: the program's
 * opening card as drawn at its build, as the JVM's LauncherSplash takes it. A native program draws its first window
 * before a card of its own could, so the splash stands until then: the program claims its launcher's run as it starts
 * ([claim]) and says once its window has drawn ([handOver]); where it ends with nothing said, the launcher puts the
 * splash away itself. The launcher names its claim in `TOOLKIT_LAUNCHED` (its id, its start, the claim's name): a pipe
 * on Windows, a socket on Linux, which takes one connection only, so a program this one starts finds it taken. macOS has
 * no launcher of the toolkit's before the program.
 */
object LauncherSplash {
    private val said = AtomicInt(0)

    /** The claim of this run, made as the program starts: null where no launcher of its own started it. */
    private val claim: Long? = environmentVariable("TOOLKIT_LAUNCHED")?.split(' ', limit = 3)?.let { parts ->
        val named = parts.getOrNull(2)?.takeIf { it.isNotEmpty() && parts[0].toLongOrNull() != null } ?: return@let null
        connectClaim(named)
    }

    /** Whether a launcher of this program's own started it, and its splash may be up. */
    val launched: Boolean get() = claim != null

    /** Puts the splash away now that [window], the program's first window, has drawn: under the window first. */
    fun handOver(window: Long) = say("close $window\n")

    /** Puts the splash away with no window in its place: a run that shows none. */
    fun close() = say("close 0\n")

    private fun say(what: String) {
        val claim = claim ?: return
        if (!said.compareAndSet(0, 1)) return
        writeClaim(claim, what)
    }
}

/** The claim [named] connected to, as a handle of the system's; null where it is taken or gone. */
internal expect fun connectClaim(named: String): Long?

/** Writes [what] to the [claim] and closes it. */
internal expect fun writeClaim(claim: Long, what: String)

/** The variable [name] of this process's environment, or null. */
internal expect fun environmentVariable(name: String): String?
