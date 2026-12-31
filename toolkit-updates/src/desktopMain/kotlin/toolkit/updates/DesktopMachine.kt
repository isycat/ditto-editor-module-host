package toolkit.updates

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

internal actual fun machineOf(config: UpdaterConfig, program: String, version: String?, log: (String) -> Unit): Machine? =
    if (hasNoOwnUpdates()) null else DesktopMachine(config, program, version, log, ProgramPlace(updatedProgram(), log = log))

/** Updates on Windows, macOS and Linux: finds a release, and has the [place] bring it in. */
internal class DesktopMachine(
    private val config: UpdaterConfig,
    private val program: String,
    private val said: String?,
    private val log: (String) -> Unit,
    private val place: Place,
) : Machine {
    private val running = said?.let(Version::of)
    private val one = Mutex()

    override val canUpdate: Boolean get() = running != null && place.program != null

    override fun start(arguments: List<String>, settles: Duration?) {
        answerTrial(program, said)
        if (!canUpdate) return
        waitForTheOneBefore()
        if (goesBack(arguments)) end()
        if (settles != null) CoroutineScope(SupervisorJob() + waiting).launch {
            delay(settles)
            runsWell()
        }
    }

    /** What [startAnew] left word of may still hold what only one run of the program can. */
    private fun waitForTheOneBefore() {
        val before = kept().ends ?: return
        val since = TimeSource.Monotonic.markNow()
        runBlocking { while (processRuns(before) && since.elapsedNow() < ENDS_WITHIN) delay(20) }
        keep { it.copy(ends = null) }
    }

    /**
     * Counts this start of a version that was just put in place, and goes back to the one before where it never got as far
     * as [runsWell] in [MOST_STARTS] starts: true where it did, the program then to end at once.
     */
    fun goesBack(arguments: List<String>): Boolean {
        val trying = kept().trying ?: return false
        if (Version.of(trying.version) != running) return false
        if (trying.starts < MOST_STARTS) {
            keep { it.copy(trying = trying.copy(starts = trying.starts + 1)) }
            return false
        }
        keep { it.copy(trying = null, broken = trying.version) }
        return try {
            place.goBack(trying.before)
            log("version ${trying.version} did not get going in ${trying.starts} starts: the one before it is back")
            place.start(arguments)
            true
        } catch (problem: Exception) {
            log("version ${trying.version} did not get going in ${trying.starts} starts, and the one before it could not be put back: ${problem.message}")
            false
        }
    }

    override fun runsWell() {
        if (!canUpdate) return
        val trying = kept().trying
        // Another copy of the program put a version in place that has not run yet: what it would go back to stays.
        if (trying != null && Version.of(trying.version) != running) return
        // One that did not start is of no more interest once a later one runs.
        keep { state -> state.copy(trying = null, broken = state.broken?.takeIf { broken -> Version.of(broken).let { it != null && it > running!! } }) }
        runCatching { place.tidy() }
    }

    override suspend fun check(): Update? = withContext(waiting) {
        if (place.program == null) return@withContext null.also { log("no updates: the program runs from no single file") }
        val running = running ?: return@withContext null.also { log("no updates: \"$said\" is no version") }
        try {
            if (!place.writable()) return@withContext null.also { log("no updates: the program's directory cannot be written to") }
            val file = newest(running) ?: return@withContext null
            when {
                kept().broken == file.version.toString() -> null.also { log("version ${file.version} does not start here, and is left alone") }
                runCatching { place.holds(file) }.getOrDefault(false) -> null.also { log("version ${file.version} is in place for the next start") }
                else -> Update(file.version.toString()) { progress, step -> bring(file, progress, step) }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            null.also { log("no updates: ${failure.message ?: failure}") }
        }
    }

    private fun newest(running: Version): ReleaseFile? {
        val root = "${config.server.api}/repos/${config.repository}/releases"
        val newer = ArrayList<Pair<Version, String>>()
        for (page in 1..MOST_PAGES) {
            val listed = place.read("$root?per_page=$PAGE&page=$page") ?: throw UpdateFailure(UpdateProblem.OFFLINE, "${config.repository} has no releases to read, or GitHub was not reached")
            val (found, count) = ReleaseManifest.newer(listed.decodeToString(), config.releases, running)
            newer += found
            if (count < PAGE) break
        }
        newer.sortBy { it.first }
        val (version, tag) = newer.removeLastOrNull() ?: return null
        return try {
            signed(version, tag)
        } catch (failure: UpdateFailure) {
            if (failure.problem != UpdateProblem.DAMAGED) throw failure
            // One that does not start here is no way on: the one before it may be.
            val broken = kept().broken
            newestKnown(newer.filter { it.first.toString() != broken })?.also { log("$tag cannot be taken (${failure.message}): ${it.tag} comes first") } ?: throw failure
        }
    }

    /**
     * The newest of [releases], the oldest first, that is signed with a key this program knows, where the newest of all is
     * not: its keys were changed more than once since this version, and the one found knows the later ones. A key signs
     * from one release up to another, so those this program knows come first, and halving finds the last of them.
     */
    private fun newestKnown(releases: List<Pair<Version, String>>): ReleaseFile? {
        var found: ReleaseFile? = null
        var from = 0
        var until = releases.size
        while (from < until) {
            val at = (from + until) / 2
            val (version, tag) = releases[at]
            val file = try {
                signed(version, tag)
            } catch (failure: UpdateFailure) {
                if (failure.problem != UpdateProblem.DAMAGED) throw failure
                null
            }
            if (file != null) { found = file; from = at + 1 } else until = at
        }
        return found
    }

    /** This system's file of the release [tag], its signature checked; null where the release has none. */
    private fun signed(version: Version, tag: String): ReleaseFile? {
        val manifest = place.read(address(tag, config.releases.manifest)) ?: throw UpdateFailure(UpdateProblem.OFFLINE, "$tag's manifest cannot be read")
        return ReleaseManifest.file(manifest.decodeToString(), program, version, tag, place.system, config.publicKeys)
            ?: null.also { log("$tag has no file for ${place.system}") }
    }

    private fun address(tag: String, file: String) = "${config.server.site}/${config.repository}/releases/download/$tag/$file"

    /** Puts [file] in the program's place, one at a time however often it is asked for: why it did not, null where it did. */
    private suspend fun bring(file: ReleaseFile, progress: (Float) -> Unit, step: (UpdateStep) -> Unit): UpdateProblem? = one.withLock {
        withContext(waiting) {
            val version = file.version.toString()
            try {
                if (!runCatching { place.holds(file) }.getOrDefault(false)) {
                    step(UpdateStep.DOWNLOADING)
                    val downloaded = place.download(address(file.tag, file.name), file, progress)
                    val before = place.install(downloaded, program, file.version, step)
                    keep { it.copy(trying = Trying(version, 0, before)) }
                    log("version $version is in place for the next start")
                }
                null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val problem = (failure as? UpdateFailure)?.problem ?: UpdateProblem.NOT_IN_PLACE
                if (problem == UpdateProblem.DOES_NOT_START) keep { it.copy(broken = version) }
                log("version $version was not put in place: ${failure.message}")
                problem
            }
        }
    }

    override fun startAnew(arguments: List<String>): Boolean {
        if (place.program == null) return false
        keep { it.copy(ends = processId()) }
        return try {
            place.start(arguments)
            true
        } catch (failure: Exception) {
            keep { it.copy(ends = null) }
            log("the program could not be started anew: ${failure.message}")
            false
        }
    }

    override fun end() = endRun()

    private fun kept(): Kept = runCatching { Kept.of(place.kept.orEmpty()) }.getOrDefault(Kept())

    private fun keep(change: (Kept) -> Kept) {
        val now = kept()
        val next = change(now)
        if (next != now) runCatching { place.kept = next.text }.onFailure { log("could not keep word of an update: ${it.message}") }
    }

    /** The version just put in place, how often it was started since, and the file name of the one before it. */
    private data class Trying(val version: String, val starts: Int, val before: String)

    /** What one run tells the next, beside the program and only while there is something to tell. */
    private data class Kept(
        val trying: Trying? = null,
        /** The version that does not start here. */
        val broken: String? = null,
        /** The process that started the program anew, and ends. */
        val ends: Long? = null,
    ) {
        val text: String
            get() = listOfNotNull(trying?.let { "trying ${it.version} ${it.starts} ${it.before}\n" }, broken?.let { "broken $it\n" }, ends?.let { "ends $it\n" }).joinToString("")

        companion object {
            fun of(text: String): Kept {
                val said = text.lines().associate { it.substringBefore(' ') to it.substringAfter(' ', "").trim() }
                val trying = said["trying"]?.split(' ', limit = 3)?.takeIf { it.size == 3 }
                return Kept(trying?.let { (version, starts, before) -> Trying(version, starts.toIntOrNull() ?: 0, before) }, said["broken"], said["ends"]?.toLongOrNull())
            }
        }
    }

    private companion object {
        const val PAGE = 100
        const val MOST_PAGES = 5
        const val MOST_STARTS = 3
        val ENDS_WITHIN = 10.seconds
    }
}
