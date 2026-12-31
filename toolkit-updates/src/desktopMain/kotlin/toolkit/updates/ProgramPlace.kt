package toolkit.updates

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.Sha256
import toolkit.files.hexOf
import toolkit.shell.ChildProcess
import toolkit.shell.Web
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** The environment variable that tells a run it is a trial, and names the file it answers in. */
internal const val TRIAL = "TOOLKIT_UPDATE_TRIAL"

/** What runs the program people start, which a new version takes the place of; null run from a build, or from a directory of many files. */
internal expect fun updatedProgram(): FilePath?

/** The system as a release's manifest names it. */
internal expect val updateSystemName: String

/** The variable [name] of this run's environment. */
internal expect fun environmentOf(name: String): String?

/** What this program's launcher told it alone, emptied for a program it starts: jpackage's, told what another's was, runs none. */
internal expect fun launcherVariables(): Map<String, String>

/** Now, in ms since 1970. */
internal expect fun millisNow(): Long

/** This process's id. */
internal expect fun processId(): Long

/** Writes [bytes] at the end of [file], made where it is not there; fails where they do not all fit. */
internal expect fun appendTo(file: FilePath, bytes: ByteArray)

/** Lets the person run [file], where a system asks for that. */
internal expect fun makeRunnable(file: FilePath)

/** Gives [file] the second name [other], both then the same file; false where the system does not. */
internal expect fun linkFile(file: FilePath, other: FilePath): Boolean

/** Starts [command] as the person's own, which outlives this program. */
internal expect fun startForPerson(command: List<String>)

/** Ends this run at once, well. */
internal expect fun endRun(): Nothing

/** Whether programs of this system never update themselves: a phone's, on the JVM's half of a common program. */
internal expect fun hasNoOwnUpdates(): Boolean

/** Whether the process [id] still runs. */
internal expect fun processRuns(id: Long): Boolean

/** What calls that wait for the disk or the web run on. */
internal expect val waiting: CoroutineContext

/** What an update asks of the system the program runs on: the web, the disk and the program's own file. Each call waits. */
internal interface Place {
    /** What a release's manifest calls this system: `windows-x64`, `linux-x64`, `macos-arm64`. */
    val system: String

    /** What a new version takes the place of: the program's one file, on a Mac its bundle; null where it runs from no such thing. */
    val program: FilePath?

    /** What one run of the program keeps for the next; null for nothing. */
    var kept: String?

    /** Whether the program's place has [file]'s version already, as another copy of the program running put it there. */
    fun holds(file: ReleaseFile): Boolean

    /** Whether the program's place lets a new version in. */
    fun writable(): Boolean

    /** What [url] holds; null where it cannot be read. */
    fun read(url: String): ByteArray?

    /** Downloads [file] from [url] beside the program, [told] how much of it is there, and gives it only where it is the file that was signed. */
    suspend fun download(url: String, file: ReleaseFile, told: (Float) -> Unit): FilePath

    /** Runs the [downloaded] version of the program [id] once, unseen, and puts it in the program's place where it said it is [version]; gives the name the one before it is kept under, beside it. Tells which [step] it is at. */
    suspend fun install(downloaded: FilePath, id: String, version: Version, step: (UpdateStep) -> Unit = {}): String

    /** Lets go of the versions before this one, and of downloads nobody finished. */
    fun tidy()

    /** Puts the version kept under the name [before] back in the program's place. */
    fun goBack(before: String)

    /** Starts the program as the person's own, with [arguments]. */
    fun start(arguments: List<String>)
}

/** Where this run is only the running version's look at a new one ([ProgramPlace.install]), says that [program] (its id) of [version] starts, and ends. */
internal fun answerTrial(program: String, version: String?) {
    val answer = environmentOf(TRIAL)?.takeIf { it.isNotBlank() } ?: return
    // Not written, there is no answer, and the version is not taken.
    runCatching { Disk.write(FilePath.of(answer), trialAnswer(program, version.orEmpty()).encodeToByteArray()) }
    endRun()
}

internal fun trialAnswer(program: String, version: String) = "$program $version"

/**
 * Updates of a program that is one file ([program]; toolkit.packaging.SingleFile), or on a Mac one bundle.
 *
 * A new version is downloaded beside it, checked, and run once where nobody sees it ([TRIAL]), which also unpacks it, so
 * its first start is as quick as any. Only once that run said what it is does it take the program's name. The one before
 * keeps running from its own file, under another name, which is kept until the new one has run ([tidy], [goBack]).
 */
internal class ProgramPlace(
    program: FilePath?,
    override val system: String = updateSystemName,
    private val trialTakes: Duration = 5.minutes,
    /** How long a trial that answered has to end by itself. */
    private val trialEnds: Duration = 5.seconds,
    /** How much is asked for at a time. */
    private val piece: Int = 8 shl 20,
    private val pauses: List<Long> = listOf(500, 2_000, 5_000, 10_000),
    /** The web: an address read whole, and a part of one. */
    private val whole: (String) -> ByteArray? = { Web.get(it) },
    private val part: (String, Long, Int) -> ByteArray? = { url, from, length -> Web.part(url, from, length) },
    /** Hears of each step what it took, and of a long one that it is still at it. */
    private val log: (String) -> Unit = {},
) : Place {
    /** Whole from the start, however the program was named: the directory a short name is read from may be another later. */
    override val program: FilePath? = program?.let { named -> runCatching { Disk.absolute(named) }.getOrNull() }

    private val file get() = checkNotNull(program)
    private val directory get() = checkNotNull(file.parent)

    /** What a program's name has to end in to be one, on Windows and for a Mac's bundle; none on Linux, where a dot in its name is only that. */
    private val ending: String get() = if (system.startsWith("windows") || ends("app")) ".${file.extension}" else ""
    private val base: String get() = file.name.removeSuffix(ending)

    private fun ends(extension: String) = file.extension.equals(extension, ignoreCase = true)

    private fun beside(what: String) = directory.resolve("$base.${processId()}.$what")

    override fun holds(file: ReleaseFile): Boolean {
        if (!ends("app")) return Disk.size(this.file) == file.size && Disk.sha256(this.file).equals(file.sha256, ignoreCase = true)
        return named(this.file, "CFBundleShortVersionString")?.let(Version::of) == file.version
    }

    /** Beside the program, as it is of that copy of it alone; gone where it says nothing. */
    private val word get() = directory.resolve(".$base.update")

    override var kept: String?
        get() = if (Disk.kind(word) == FileKind.FILE) Disk.read(word).decodeToString() else null
        set(value) = if (value.isNullOrEmpty()) Disk.delete(word) else Disk.write(word, value.encodeToByteArray())

    override fun writable(): Boolean {
        val probe = beside("check")
        return runCatching { Disk.writeUnflushed(probe, ByteArray(0)); Disk.delete(probe) }.isSuccess
    }

    override fun read(url: String): ByteArray? = whole(url)

    override suspend fun download(url: String, file: ReleaseFile, told: (Float) -> Unit): FilePath {
        val packed = ends("app")
        val to = beside(if (packed) "download.zip" else "new$ending")
        val since = TimeSource.Monotonic.markNow()
        try {
            Disk.delete(to)
            var at = 0L
            val sha = Sha256()
            while (at < file.size) {
                currentCoroutineContext().ensureActive()
                val length = minOf(piece.toLong(), file.size - at).toInt()
                val bytes = pieceOf(url, at, length)
                // What is written is what was read: its hash is of the bytes as they came, checked against the disk below.
                appendTo(to, bytes)
                at += bytes.size
                told(at.toFloat() / file.size)
            }
            if (Disk.size(to) != file.size) throw UpdateFailure(UpdateProblem.DAMAGED, "the download is not whole")
            at = 0
            while (at < file.size) {
                val bytes = Disk.read(to, at, piece)
                if (bytes.isEmpty()) break
                sha.update(bytes)
                at += bytes.size
            }
            if (hexOf(sha.digest()) != file.sha256) throw UpdateFailure(UpdateProblem.DAMAGED, "the download is not the file that was released")
            if (!packed) makeRunnable(to)
            log("version ${file.version} is downloaded and checked, ${file.size shr 20} MB in ${told(since)}")
            return to
        } catch (failed: Throwable) {
            runCatching { Disk.delete(to) }
            throw failed
        }
    }

    /** [length] bytes from [at], asked for again where the network failed for a moment. */
    private suspend fun pieceOf(url: String, at: Long, length: Int): ByteArray {
        for (pause in pauses) {
            part(url, at, length)?.takeIf { it.size == length }?.let { return it }
            delay(pause)
        }
        throw UpdateFailure(UpdateProblem.OFFLINE, "the download stopped")
    }

    override suspend fun install(downloaded: FilePath, id: String, version: Version, step: (UpdateStep) -> Unit): String {
        val unpacked = if (downloaded.extension == "zip") beside("unpacked") else null
        try {
            step(UpdateStep.TRYING)
            val new = if (unpacked == null) downloaded else bundleIn(downloaded, unpacked)
            tryOut(new, id, version)
            step(UpdateStep.REPLACING)
            val since = TimeSource.Monotonic.markNow()
            return swap(new).name.also { log("version $version took the program's place in ${told(since)}") }
        } finally {
            runCatching { Disk.delete(downloaded) }
            unpacked?.let { runCatching { removeTree(it) } }
        }
    }

    /** The one bundle in [zip], unpacked to [to] with macOS' own tool, which keeps its links and permissions, its signature still whole. */
    private fun bundleIn(zip: FilePath, to: FilePath): FilePath {
        removeTree(to)
        if (run("/usr/bin/ditto", "-x", "-k", zip.text, to.text) != 0) throw UpdateFailure(UpdateProblem.DAMAGED, "the download could not be unpacked")
        val bundle = Disk.entries(to).map { it.path }.singleOrNull { it.name.endsWith(".app") } ?: throw UpdateFailure(UpdateProblem.DOES_NOT_START, "the download holds no program")
        if (run("/usr/bin/codesign", "--verify", "--deep", "--strict", bundle.text) != 0) throw UpdateFailure(UpdateProblem.DOES_NOT_START, "the download holds no whole program")
        return bundle
    }

    private fun run(vararg command: String): Int? {
        val process = ChildProcess.start(command.toList()) ?: return null
        process.closeInput()
        val buffer = ByteArray(4096)
        while (process.read(buffer) > 0) Unit
        while (process.readErrors(buffer) > 0) Unit
        return process.waitFor().also { process.close() }
    }

    /** The program in [new]: itself, or the one a bundle names as its own. */
    private fun runs(new: FilePath): FilePath {
        if (!new.extension.equals("app", ignoreCase = true)) return new
        return new.resolve("Contents/MacOS/${named(new, "CFBundleExecutable") ?: new.nameWithoutExtension}")
    }

    /** What the [bundle]'s property list has under [key]. */
    private fun named(bundle: FilePath, key: String): String? {
        val names = Disk.read(bundle.resolve("Contents/Info.plist")).decodeToString()
        return Regex("<key>$key</key>\\s*<string>([^<]+)</string>").find(names)?.groupValues?.get(1)
    }

    /**
     * Runs [new] as a trial, and fails where it does not say that it is [version] of the program [id]. Its answer is all
     * that is waited for: not that it ends, for more than a moment, and not that its output does, which whatever it
     * started may hold open long after it.
     */
    private suspend fun tryOut(new: FilePath, id: String, version: Version) {
        // Beside the program as all of an update is, and not among the system's temporary files.
        val answers = beside("trial")
        val answer = answers.resolve("answer")
        val over = Job()
        try {
            removeTree(answers)
            Disk.makeDirectories(answers)
            log("version $version is started once, to see that it does")
            val since = TimeSource.Monotonic.markNow()
            val process = ChildProcess.start(listOf(runs(new).text), directory, launcherVariables() + (TRIAL to answer.text)) ?: throw UpdateFailure(UpdateProblem.DOES_NOT_START, "the new version does not start")
            process.closeInput()
            readAway(process, over)
            fun answered(): Boolean {
                val said = runCatching { if (Disk.kind(answer) == FileKind.FILE) Disk.read(answer).decodeToString().trim() else "" }.getOrDefault("")
                return said.substringBeforeLast(' ') == id && Version.of(said.substringAfterLast(' ')) == version
            }
            try {
                var next = STILL_AT_IT
                while (process.exitCode == null && !answered() && since.elapsedNow() < trialTakes) {
                    delay(50)
                    if (since.elapsedNow() < next) continue
                    log("version $version has not answered yet, ${told(since)} after its start")
                    next += STILL_AT_IT
                }
                if (!answered()) {
                    val ended = process.exitCode?.let { "ended with $it" } ?: "still ran"
                    throw UpdateFailure(UpdateProblem.DOES_NOT_START, "the new version does not start: no answer in ${told(since)}, when it $ended")
                }
                log("version $version answered in ${told(since)}")
                val answeredAt = TimeSource.Monotonic.markNow()
                while (process.exitCode == null && answeredAt.elapsedNow() < trialEnds) delay(50)
                if (process.exitCode == null) log("version $version had not ended ${told(answeredAt)} after its answer, and was stopped")
            } finally {
                if (process.exitCode == null) process.end()
            }
        } finally {
            over.complete()
            runCatching { removeTree(answers) }
        }
    }

    /** Reads what [process] prints, so that it never waits for that, on no one's time: until its output ends, and the trial is [over]. */
    private fun readAway(process: ChildProcess, over: Job) {
        val scope = CoroutineScope(SupervisorJob() + waiting)
        val readers = listOf(process::read, process::readErrors).map { read ->
            scope.launch { val buffer = ByteArray(4096); while (read(buffer) > 0) Unit }
        }
        scope.launch {
            readers.forEach { it.join() }
            over.join()
            process.close()
        }
    }

    private fun told(since: TimeSource.Monotonic.ValueTimeMark): String = "${since.elapsedNow().inWholeMilliseconds / 100 / 10.0} s"

    /** Gives [new] the program's name, in one step where the system can, and the one that had it another. */
    private fun swap(new: FilePath): FilePath {
        val before = beside("prev$ending")
        // Another update before this one, in the same run, which has not been started since.
        if (Disk.kind(before) != null) removeTree(before)
        val linked = Disk.kind(file) == FileKind.FILE && linkFile(file, before)
        try {
            if (!linked) Disk.move(file, before)
            Disk.move(new, file)
        } catch (failed: Exception) {
            if (linked) runCatching { Disk.delete(before) } else if (Disk.kind(file) == null) Disk.move(before, file)
            throw UpdateFailure(UpdateProblem.NOT_IN_PLACE, "the new version could not be put in place", cause = failed)
        }
        return before
    }

    override fun goBack(before: String) {
        val kept = directory.resolve(before)
        if (kept.parent != directory || Disk.kind(kept) == null) throw UpdateFailure(UpdateProblem.NOT_IN_PLACE, "it is not there any more")
        val aside = beside("failed$ending")
        Disk.move(file, aside)
        try {
            Disk.move(kept, file)
        } catch (failed: Exception) {
            Disk.move(aside, file)
            throw failed
        }
    }

    override fun tidy() {
        val left = Regex(Regex.escape(base) + "\\.\\d+\\.(prev|failed|new|download|unpacked|check|trial)" + "(" + Regex.escape(ending) + "|\\.zip)?")
        for (entry in Disk.entries(directory)) {
            val what = left.matchEntire(entry.path.name)?.groupValues?.get(1) ?: continue
            // Another copy of the program may be at its download now.
            if (what != "prev" && what != "failed" && millisNow() - entry.modified < A_DAY) continue
            // One that still runs from its file goes another time.
            runCatching { removeTree(entry.path) }
        }
    }

    override fun start(arguments: List<String>) = startForPerson(listOf(runs(file).text) + arguments)

    private fun removeTree(path: FilePath) {
        val stat = Disk.stat(path) ?: return
        if (stat.kind == FileKind.DIRECTORY) for (inside in Disk.list(path)) removeTree(inside.path)
        Disk.delete(path)
    }

    private companion object {
        val STILL_AT_IT = 30.seconds
        const val A_DAY = 24 * 60 * 60 * 1000L
    }
}
