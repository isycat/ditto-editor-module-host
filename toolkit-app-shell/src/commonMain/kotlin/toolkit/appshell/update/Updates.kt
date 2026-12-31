package toolkit.appshell.update

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import toolkit.files.FilePath
import toolkit.files.Preferences
import toolkit.text.loc
import toolkit.updates.Update
import toolkit.updates.UpdateProblem
import toolkit.updates.UpdateStep
import toolkit.updates.Updater

/** Today's date where the person is, as 2026-12-31. */
internal expect fun dateToday(): String

/**
 * The question whether to update a program, which [updater] does. At its start the program looks for a newer version
 * ([look]) and asks about it ([asking]); the person takes it now ([now]), for the next launch ([nextLaunch]) or not today
 * ([notToday]). Whatever goes wrong, the program that runs stays in its place, and goes on.
 *
 * What was chosen is kept in the program's [preferences]. [version] is the one that runs.
 */
class Updates internal constructor(
    val version: String,
    private val preferences: Preferences,
    private val updater: Does,
    private val today: () -> String,
) {
    constructor(updater: Updater, version: String, preferences: Preferences) : this(version, preferences, Does.By(updater), ::dateToday)

    /** The version the person is asked about; null while nothing is asked. */
    var asking: Update? by mutableStateOf(null)
        private set

    /** Whether the version asked about is on its way in, the person waiting for it. */
    var working: Boolean by mutableStateOf(false)
        private set

    /** How much of it is downloaded, from 0 to 1; null while it is not known, or once it is all there and being put in place. */
    var share: Float? by mutableStateOf(null)
        private set

    /** What is being done to bring it in; null until it began. */
    var step: UpdateStep? by mutableStateOf(null)
        private set

    /** Why the update the person waited for was not made; null while it was not refused. */
    var failure: String? by mutableStateOf(null)
        private set

    /** Set once the person no longer waits for what is on its way: it is there at the next launch. */
    private var left = false

    /** Looks for a newer version, once, as the program starts, and asks about it or, where the person said so before, brings it in unasked. */
    suspend fun look() {
        val later = kept(LATER) == today()
        if (later && kept(NEXT) == null) return
        val found = updater.check() ?: return
        if (kept(NEXT) == found.version) return quietly(found)
        if (!later) asking = found
    }

    /** Asks no more until tomorrow. */
    fun notToday() {
        keep(LATER, today())
        asking = null
        failure = null
    }

    /** Brings the version asked about in while the person works, for the program's next start; one already on its way goes on unseen. */
    suspend fun nextLaunch() {
        val chosen = asking ?: return
        asking = null
        keep(NEXT, chosen.version)
        if (working) left = true else quietly(chosen)
    }

    /** One that does not start here is left alone; any other that did not arrive is brought in at the next start. */
    private suspend fun quietly(update: Update) {
        if (update.install() || update.problem == UpdateProblem.DOES_NOT_START) keep(NEXT, "")
    }

    /**
     * Brings the version asked about in while the person waits, then runs [restart], in which the program closes as it
     * always does, asking about work unsaved, and starts anew ([startsAnew]). Where the person stays after all, it
     * is there at the next launch.
     */
    suspend fun now(restart: () -> Unit) {
        val chosen = asking ?: return
        if (working) return
        working = true
        left = false
        share = null
        step = null
        failure = null
        try {
            if (chosen.install({ step = it }) { share = it.takeIf { it < 1f } }) {
                asking = null
                keep(NEXT, "")
                if (!left) restart()
            } else if (!left) {
                failure = when (chosen.problem) {
                    UpdateProblem.OFFLINE -> "The download stopped. Check the connection to the internet."
                    UpdateProblem.DAMAGED -> "The download is not the file that was released."
                    UpdateProblem.DOES_NOT_START -> "The new version does not start."
                    else -> "The new version could not be put in place."
                }.loc
            }
        } finally {
            working = false
        }
    }

    /** Puts away why an update was not made. */
    fun close() {
        asking = null
        failure = null
    }

    /** Starts the program anew, to open [files]: called as the one that runs has let everything go and ends. */
    fun startsAnew(files: List<FilePath>) {
        updater.startAnew(files.map { it.text })
    }

    /** The program runs well: a version just put in place stays, and the one before it goes. */
    fun started() = updater.runsWell()

    private fun kept(key: String): String? = runCatching { preferences.read(key) }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }

    private fun keep(key: String, value: String) {
        if (kept(key).orEmpty() != value) runCatching { preferences.write(key, value) }
    }

    /** What is asked of an [Updater]. */
    internal interface Does {
        suspend fun check(): Update?
        fun runsWell()
        fun startAnew(arguments: List<String>): Boolean

        class By(private val updater: Updater) : Does {
            override suspend fun check() = updater.check()
            override fun runsWell() = updater.runsWell()
            override fun startAnew(arguments: List<String>) = updater.startAnew(arguments)
        }
    }

    private companion object {
        /** The date the person put the question off on. */
        const val LATER = "update.later"

        /** The version to be there at the next launch, while it is not yet. */
        const val NEXT = "update.next"
    }
}
