package toolkit.appshell.update

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import toolkit.files.FilePath
import toolkit.files.Preferences
import toolkit.text.loc
import kotlin.coroutines.CoroutineContext

/** What an update asks of the system the program runs on: the web, the disk and the program's own file. Each call waits. */
internal interface UpdateSystem {
    /** What a release's manifest calls this system: `windows-x64`, `linux-x64`, `macos-arm64`. */
    val name: String

    /** What a new version takes the place of: the program's one file, on a Mac its bundle; null where it runs from no such thing. */
    val program: FilePath?

    /** Today's date where the person is, as 2026-12-31. */
    val today: String

    /** What its calls run on. */
    val waits: CoroutineContext

    /** Whether the program's place has [file]'s version already, as another copy of the program running put it there. */
    fun holds(file: ReleaseFile): Boolean

    /** Whether the program's place lets a new version in. */
    fun writable(): Boolean

    /** What [url] holds; null where it cannot be read. */
    fun read(url: String): ByteArray?

    /** Downloads [file] from [url] beside the program, [told] how much of it is there, and gives it only where it is the file that was signed. */
    suspend fun download(url: String, file: ReleaseFile, told: (Float) -> Unit): FilePath

    /** Runs the [downloaded] version of the program [id] once, unseen, and puts it in the program's place where it said it is [version]; gives where the one before it is kept. */
    suspend fun install(downloaded: FilePath, id: String, version: Version): FilePath

    /** Lets go of the versions before this one, and of downloads nobody finished. */
    fun tidy()

    /** Puts [before] back in the program's place. */
    fun goBack(before: FilePath)

    /** Starts the program as the person's own, to open [files]. */
    fun start(files: List<FilePath>)
}

/** This system's updates; null where a program has none, as in a browser. */
internal expect fun updateSystem(): UpdateSystem?

/** A newer version the person is asked about. */
class NewVersion internal constructor(internal val file: ReleaseFile) {
    val version: String get() = file.version.toString()
}

/**
 * A program's updates, as its [config] has them. At its start it looks for a newer version ([look]) and asks about it
 * ([asking]); the person takes it now ([now]), for the next launch ([nextLaunch]) or not today ([notToday]). Whatever goes
 * wrong, the program that runs stays in its place, and goes on.
 *
 * What was chosen is kept in the program's [preferences].
 */
class Updates internal constructor(
    private val config: UpdaterConfig,
    /** The program's id, which its releases are signed for. */
    private val program: String,
    private val running: Version,
    private val preferences: Preferences,
    private val log: (String) -> Unit,
    private val system: UpdateSystem,
) {
    /** The version that runs. */
    val version: String get() = running.toString()

    /** The version the person is asked about; null while nothing is asked. */
    var asking: NewVersion? by mutableStateOf(null)
        private set

    /** Whether the version asked about is on its way in, the person waiting for it. */
    var working: Boolean by mutableStateOf(false)
        private set

    /** How much of it is downloaded, from 0 to 1; null while it is not known, or once it is all there and being put in place. */
    var share: Float? by mutableStateOf(null)
        private set

    /** Why the update the person waited for was not made; null while it was not refused. */
    var failure: String? by mutableStateOf(null)
        private set

    /** Set once the person no longer waits for what is on its way: it is there at the next launch. */
    private var left = false

    /** Looks for a newer version, once, as the program starts, and asks about it or, where the person said so before, brings it in unasked. */
    suspend fun look() {
        if (kept(LATER) == system.today && kept(NEXT) == null) return
        val found = try {
            withContext(system.waits) { if (system.writable()) newest() else null.also { log("no updates: the program's directory cannot be written to") } }
        } catch (problem: UpdateProblem) {
            return log("no updates: ${problem.message}")
        } ?: return
        val version = found.version.toString()
        if (kept(BROKEN) == version) return log("version $version did not start here, and is left alone")
        if (withContext(system.waits) { runCatching { system.holds(found) }.getOrDefault(false) }) return log("version $version is in place for the next start")
        if (kept(NEXT) == version) return quietly(found)
        if (kept(LATER) == system.today) return
        asking = NewVersion(found)
    }

    private fun newest(): ReleaseFile? {
        val root = "${config.server.api}/repos/${config.repository}/releases"
        var newest: Pair<Version, String>? = null
        for (page in 1..MOST_PAGES) {
            val listed = system.read("$root?per_page=$PAGE&page=$page") ?: throw UpdateProblem("${config.repository} has no releases to read, or GitHub was not reached")
            val (found, count) = ReleaseManifest.newest(listed.decodeToString(), config.releases, newest?.first ?: running)
            if (found != null) newest = found
            if (count < PAGE) break
        }
        val (version, tag) = newest ?: return null
        val manifest = system.read(address(tag, config.releases.manifest)) ?: throw UpdateProblem("$tag's manifest cannot be read")
        return ReleaseManifest.file(manifest.decodeToString(), program, version, tag, system.name, config.publicKey)
            ?: null.also { log("$tag has no file for ${system.name}") }
    }

    private fun address(tag: String, file: String) = "${config.server.site}/${config.repository}/releases/download/$tag/$file"

    /** Asks no more until tomorrow. */
    fun notToday() {
        keep(LATER, system.today)
        asking = null
        failure = null
    }

    /** Brings the version asked about in while the person works, for the program's next start; one already on its way goes on unseen. */
    suspend fun nextLaunch() {
        val chosen = asking ?: return
        asking = null
        keep(NEXT, chosen.version)
        if (working) left = true else quietly(chosen.file)
    }

    private suspend fun quietly(file: ReleaseFile) {
        try {
            bring(file) {}
        } catch (problem: UpdateProblem) {
            log("version ${file.version} was not installed: ${problem.message}")
        }
    }

    /**
     * Brings the version asked about in while the person waits, then runs [restart], in which the program closes as it
     * always does, asking about work unsaved, and starts anew ([startsAnew]). Where the person stays after all, it is there
     * at the next launch.
     */
    suspend fun now(restart: () -> Unit) {
        val chosen = asking ?: return
        if (working) return
        working = true
        left = false
        share = null
        failure = null
        try {
            bring(chosen.file) { share = it.takeIf { it < 1f } }
            asking = null
            if (!left) restart()
        } catch (problem: UpdateProblem) {
            log("version ${chosen.version} was not installed: ${problem.message}")
            if (!left) failure = problem.message
        } finally {
            working = false
        }
    }

    /** Puts away why an update was not made. */
    fun close() {
        asking = null
        failure = null
    }

    private suspend fun bring(file: ReleaseFile, told: (Float) -> Unit) {
        val version = file.version.toString()
        try {
            withContext(system.waits) {
                if (system.holds(file)) return@withContext keep(NEXT, "")
                val downloaded = system.download(address(file.tag, file.name), file, told)
                val before = system.install(downloaded, program, file.version)
                keep(TRYING, "$version 0 ${before.text}")
                keep(NEXT, "")
                log("version $version is in place for the next start")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (problem: Exception) {
            if (problem is UpdateProblem && problem.forGood) {
                keep(BROKEN, version)
                keep(NEXT, "")
            }
            throw problem as? UpdateProblem ?: UpdateProblem(problem.message ?: "the update could not be put in place".loc, cause = problem)
        }
    }

    /** Starts the program anew, to open [files]: called as the one that runs has let everything go and ends. */
    fun startsAnew(files: List<FilePath>) {
        runCatching { system.start(files) }.onFailure { log("the program could not be started anew: ${it.message}") }
    }

    /**
     * Counts this start of a version that was just put in place, and goes back to the one before where it never got as far
     * as [started] in [MOST_STARTS] starts: true where it did, the program then to end at once. Called first thing.
     */
    internal fun goesBack(files: List<FilePath>): Boolean {
        val (version, starts, before) = kept(TRYING)?.split(' ', limit = 3)?.takeIf { it.size == 3 } ?: return false
        if (Version.of(version) != running) return false
        val count = starts.toIntOrNull() ?: 0
        if (count < MOST_STARTS) {
            keep(TRYING, "$version ${count + 1} $before")
            return false
        }
        keep(TRYING, "")
        keep(BROKEN, version)
        return try {
            system.goBack(FilePath.of(before))
            log("version $version did not start $count times: the one before it is back")
            system.start(files)
            true
        } catch (problem: Exception) {
            log("version $version did not start $count times, and the one before it could not be put back: ${problem.message}")
            false
        }
    }

    /** The program runs well: a version just put in place stays, and the one before it goes. */
    fun started() {
        val tried = kept(TRYING)?.substringBefore(' ')
        // Another copy of the program put a version in place that has not run yet: what it would go back to stays.
        if (tried != null && Version.of(tried) != running) return
        keep(TRYING, "")
        runCatching { system.tidy() }
    }

    private fun kept(key: String): String? = runCatching { preferences.read(key) }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }

    private fun keep(key: String, value: String) {
        if (kept(key).orEmpty() == value) return
        runCatching { preferences.write(key, value) }.onFailure { log("could not keep what was chosen about updates: ${it.message}") }
    }

    companion object {
        /** The updates of [program] (its id), version [version], which it has from [config]; null where it cannot be updated, [log] told why. */
        fun of(config: UpdaterConfig, program: String, version: String?, preferences: Preferences?, log: (String) -> Unit): Updates? =
            of(config, program, version, preferences, log, updateSystem())

        internal fun of(config: UpdaterConfig, program: String, version: String?, preferences: Preferences?, log: (String) -> Unit, system: UpdateSystem?): Updates? {
            if (system == null || preferences == null) return null
            if (system.program == null) return null.also { log("no updates: the program runs from no single file") }
            val running = (config.version ?: version)?.let(Version::of) ?: return null.also { log("no updates: \"${config.version ?: version}\" is no version") }
            return Updates(config, program, running, preferences, log, system)
        }

        /** The date the person put the question off on. */
        private const val LATER = "update.later"

        /** The version to be there at the next launch, while it is not yet. */
        private const val NEXT = "update.next"

        /** The version just put in place, how often it was started since, and where the one before it is. */
        private const val TRYING = "update.trying"

        /** The version that did not start here. */
        private const val BROKEN = "update.broken"
        private const val PAGE = 100
        private const val MOST_PAGES = 5
        private const val MOST_STARTS = 3
    }
}
