package toolkit.appshell

import toolkit.shell.FileOpener

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.withContext
import toolkit.files.FilePath
import toolkit.text.loc


/** How the system makes a program the opener of its files, and tells whether it is already (on the JVM, toolkit-shell's `Associations`). */
interface FileTypesSystem {
    /** Whether [app] started by [launcher] opens all its files already. */
    fun associated(app: FileOpener, launcher: FilePath): Boolean

    /** Makes [app] started by [launcher] the opener of its files, as the person asked; what it changed, a line each. */
    fun associate(app: FileOpener, launcher: FilePath): List<String>

    /** Puts right what an earlier version of the host left on the computer, asking nothing: called as a program starts, before [associated]. */
    fun tidy() {}

    /** [tidy], where the program is [app] started by [launcher], whose files it may put right too. */
    fun tidy(app: FileOpener, launcher: FilePath) = tidy()
}

/** What the system's file-type calls run on: off the interface thread, where a platform has threads for waiting on files. */
internal expect val offerContext: kotlin.coroutines.CoroutineContext

/** Where a program keeps whether it may offer to open its files ([FileTypesOffer]), which the person can turn off. */
interface FileTypesChoice {
    var offerFileTypes: Boolean
}

/**
 * The offer, as a program starts, to open its files ([app]: the editor's projects, or an app's own files)
 * when they are double-clicked, or, for a program that takes no file's default ([FileOpener.takesDefault], the IDE), to
 * be listed under Open with for them: made only where it runs from its own launcher ([launcher], the packaged executable), the
 * system can be asked ([associations]), the person has not turned it off ([FileTypesChoice.offerFileTypes]) and that
 * launcher does not open them already. The editor's project browser and window, and every app's window, show it in a bar
 * of their own ([FileTypesBar]); nothing is taken until the person says yes.
 */
class FileTypesOffer(
    private val settings: FileTypesChoice,
    private val associations: FileTypesSystem?,
    private val launcher: FilePath?,
    private val app: FileOpener,
) {
    internal val program: String get() = app.name
    internal val types: String get() = extensions(app)

    /** What the bar asks, naming the program and each kind of file that changes, as ".msplant and .plant". */
    val question: String
        get() = if (app.takesDefault) "Make {program} open {types} files when you double-click them?".loc("program" to app.name, "types" to extensions(app))
        else "List {program} under Open with for {types} files?".loc("program" to app.name, "types" to extensions(app, MOST_NAMED))

    /** The bar's yes. */
    val answer: String get() = if (app.takesDefault) "Open them with {program}".loc("program" to app.name) else "List it".loc

    /** Whether the offer stands, for the bar to show. */
    var asking by mutableStateOf(false)
        private set

    /** Whether "Don't ask again" is ticked: either answer then turns the offer off for good. */
    var dontAskAgain by mutableStateOf(false)

    /** Whether the files are being taken now, the bar's buttons waiting meanwhile. */
    var working by mutableStateOf(false)
        private set

    /** Why taking them failed, which the bar shows in place of the question; null while it has not. */
    var failure by mutableStateOf<String?>(null)
        private set

    /** Looks, off the interface thread, whether to make the offer, and makes it. */
    suspend fun look() {
        if (launcher != null && associations != null) withContext(offerContext) { runCatching { associations.tidy(app, launcher) } }
        if (!settings.offerFileTypes || app.fileTypes.isEmpty()) return
        val associations = associations ?: return
        val launcher = launcher ?: return
        val opens = withContext(offerContext) { runCatching { associations.associated(app, launcher) }.getOrDefault(false) }
        if (!opens && settings.offerFileTypes) asking = true
    }

    /** Takes the files for the launcher, off the interface thread; what it changed, for the log, or [failure] says why not. */
    suspend fun accept(): List<String> {
        val associations = associations ?: return emptyList()
        val launcher = launcher ?: return emptyList()
        if (working) return emptyList()
        working = true
        try {
            val changed = withContext(offerContext) { associations.associate(app, launcher) }
            if (dontAskAgain) settings.offerFileTypes = false
            asking = false
            return changed
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failed: Exception) {
            val why = failed.message ?: failed::class.simpleName
            failure = if (app.takesDefault) "Could not make {program} open {types} files: {why}".loc("program" to app.name, "types" to extensions(app), "why" to why)
            else "Could not list {program} under Open with: {why}".loc("program" to app.name, "why" to why)
            return emptyList()
        } finally {
            working = false
        }
    }

    /** Puts the offer aside: until the next start, or for good where "Don't ask again" is ticked. */
    fun decline() {
        if (dontAskAgain) settings.offerFileTypes = false
        asking = false
        failure = null
    }

    private companion object {
        /** How many extensions an Open with offer names before it counts the rest, so the question fits its bar. */
        const val MOST_NAMED = 3
    }
}

/**
 * [app]'s files' extensions as a sentence names them: ".kt", ".md and .txt", ".a, .b and .c"; past [most],
 * the rest counted: ".a, .b, .c and 4 more".
 */
fun extensions(app: FileOpener, most: Int = Int.MAX_VALUE): String {
    val names = app.fileTypes.map { ".${it.extension}" }.distinct()
    return when {
        names.size > most -> "{list} and {count} more".loc(names.size - most, "{list} and {count} more", "list" to names.take(most).joinToString(", ".loc(context = "between the items of a list")))
        names.size <= 1 -> names.joinToString()
        else -> "{list} and {last}".loc("list" to names.dropLast(1).joinToString(", ".loc(context = "between the items of a list")), "last" to names.last())
    }
}
