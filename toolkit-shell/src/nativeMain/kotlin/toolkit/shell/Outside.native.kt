package toolkit.shell

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import toolkit.files.FilePath
import kotlin.concurrent.AtomicReference

/**
 * What a native program hands to the machine for the person at it, as the JVM's Outside: a file shown in their file
 * manager, in front of what they are doing. So it is done only where a person is at the program: its own `main` says so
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

    /** What was asked for and not done, oldest first: `reveal` and a path. */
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

    private fun refuse(what: String): Boolean {
        while (true) {
            val now = kept.value
            if (kept.compareAndSet(now, now + what)) return false
        }
    }
}

/** Shows [path] in the file manager: true once the system took it. Each system's own way ([Outside.reveal]). */
internal expect fun showInFileManager(path: String): Boolean

/** The person's documents directory, else their home directory. */
expect fun documentsDirectory(): FilePath

/** The longest a program asked to show a file is waited for to say whether it did, seconds. */
internal const val WAIT_SECONDS = 10
