package toolkit.shell

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import toolkit.files.FilePath
import kotlin.concurrent.AtomicReference

/**
 * What a native program hands to the machine for the person at it, as the JVM's Outside: a link opened in their
 * browser, a file opened as the system opens it, a file shown in their file manager, in front of what they are doing. So it is done only where a person is at the program: its own `main` says so
 * ([forPerson]), and a run off the screen is never one ([offScreen]). Anything else, a test above all, is [refused]: it
 * starts nothing, and what it would have started is kept for a test to read.
 */
object Outside {
    /** Whether a person is at this program, set by its `main` as it starts. False in a test, a tool, a build. */
    var forPerson: Boolean = false

    /** Whether this run is off the screen, as a check or capture is: then nothing is ever started. */
    var offScreen: Boolean = false

    /** Whether what is asked for is done: a person is at the program, and it is on their screen. */
    val allowed: Boolean get() = forPerson && !offScreen

    private val kept = AtomicReference<List<String>>(emptyList())

    /** What was asked for and not done, oldest first: a command as its words, `browse` and a link, `open` or `reveal` and a path. */
    val refused: List<String> get() = kept.value

    /** Forgets what was [refused], as a test does before it looks at what it asked for itself. */
    fun forget() {
        kept.value = emptyList()
    }

    private val work = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Shows [file] in the system's file manager, as "Reveal in Finder" and "Show in Explorer" do: a file selected in its
     * directory's window, a directory opened ([showInFileManager]), off the caller's thread. [failed] says why where
     * nothing could show it. False where it is refused.
     */
    fun reveal(file: FilePath, failed: (String) -> Unit = {}): Boolean {
        if (!allowed) return refuse("reveal $file")
        work.launch {
            if (!showInFileManager(file.text)) failed("Could not show $file in the file manager")
        }
        return true
    }

    /**
     * Opens [link] in the person's browser, or their mail for a `mailto:`, off the caller's thread ([openForPerson]).
     * [failed] says why where the system could not. False where it is refused.
     */
    fun browse(link: String, failed: (String) -> Unit = {}): Boolean {
        if (!allowed) return refuse("browse $link")
        work.launch {
            if (!openForPerson(link, isLink = true)) failed("Could not open $link")
        }
        return true
    }

    /**
     * Opens [file], or shows a directory, as the system does (its program for the file's kind), off the caller's thread
     * ([openForPerson]). [failed] says why where the system could not. False where it is refused.
     */
    fun open(file: FilePath, failed: (String) -> Unit = {}): Boolean {
        if (!allowed) return refuse("open $file")
        work.launch {
            if (!openForPerson(file.text, isLink = false)) failed("Could not open $file")
        }
        return true
    }

    /**
     * Starts [command], a program and what it is given, in [directory] where one is named, as the person's own
     * ([startForPerson]), off the caller's thread; it goes on running on its own, what it prints unread. The program is
     * a path, or a name found as a terminal finds it ([findProgram]). Each word reaches it as it is, whatever is in it.
     * [failed] says why where it could not start. False where it is refused.
     */
    fun start(command: List<String>, directory: FilePath? = null, failed: (String) -> Unit = {}): Boolean {
        if (!allowed) return refuse(command.joinToString(" "))
        work.launch { startOrWhy(command, directory?.text)?.let(failed) }
        return true
    }

    /**
     * Starts [command], this very program in its new version, as [start] does, but waits until it runs, as a program about
     * to end must (toolkit.updates.Updater): why it did not start, null where it did. Not asked whether a person is here: only
     * a program updated for the person at it does this.
     */
    fun startAnew(command: List<String>): String? = startOrWhy(command, null)

    private fun refuse(what: String): Boolean {
        while (true) {
            val now = kept.value
            if (kept.compareAndSet(now, now + what)) return false
        }
    }
}

/** Shows [path] in the file manager: true once the system took it. Each system's own way ([Outside.reveal]). */
internal expect fun showInFileManager(path: String): Boolean

/**
 * Opens [target], a link where [isLink] else a file's path, as the system opens it for the person: true once the system
 * took it. Each system's own way ([Outside.browse], [Outside.open]).
 */
internal expect fun openForPerson(target: String, isLink: Boolean): Boolean

/** Starts [command] for the person in [directory] ([startForPerson]): null once it started, else why it did not. */
internal fun startOrWhy(command: List<String>, directory: String?): String? {
    val name = command.firstOrNull() ?: return "There is no program to start"
    if (directory != null && toolkit.files.Disk.kind(toolkit.files.FilePath.of(directory)) != toolkit.files.FileKind.DIRECTORY) return "Could not start $name: there is no directory $directory"
    val program = findProgram(name, directory, environmentVariable("PATH").orEmpty(), WINDOWS, ::isProgram) ?: return "Could not start $name: there is no such program"
    return if (startForPerson(listOf(program) + command.drop(1), directory)) null else "Could not start $name"
}

/** Whether this is Windows, whose programs are known by their files' endings. */
internal expect val WINDOWS: Boolean

/** Whether [path] is a file the person may run as a program. */
internal expect fun isProgram(path: String): Boolean

/**
 * Starts [command], its first word the program's file, in [directory] (the program's own where null) apart from the
 * program's processes ([OwnProcesses]), so it outlives the program: true once it started. Each system's own way ([Outside.start]).
 */
internal expect fun startForPerson(command: List<String>, directory: String?): Boolean

/** The person's documents directory, else their home directory. */
expect fun documentsDirectory(): FilePath

/** The longest a program asked to show a file is waited for to say whether it did, seconds. */
internal const val WAIT_SECONDS = 10
