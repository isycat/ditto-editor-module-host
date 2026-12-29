package toolkit.appshell.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import toolkit.appshell.offerContext
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.Sha256
import toolkit.files.hexOf
import toolkit.shell.ChildProcess
import toolkit.shell.Web
import toolkit.text.loc
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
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

/** Today's date where the person is, as 2026-12-31. */
internal expect fun dateToday(): String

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

/** Whether a person is at this program (toolkit.shell.Outside), and not a check. */
internal expect fun personIsHere(): Boolean

/** Starts [command] as the person's own, which outlives this program. */
internal expect fun startForPerson(command: List<String>)

/** Ends this run at once, well. */
internal expect fun endRun(): Nothing

internal actual fun updateSystem(): UpdateSystem? = if (personIsHere()) DesktopUpdates(updatedProgram()) else null

actual object UpdateStart {
    actual fun answerTrial(program: String, version: String?) {
        val answer = environmentOf(TRIAL)?.takeIf { it.isNotBlank() } ?: return
        // Not written, there is no answer, and the version is not taken.
        runCatching { Disk.write(FilePath.of(answer), trialAnswer(program, version.orEmpty()).encodeToByteArray()) }
        endRun()
    }

    actual fun goesBack(updates: Updates, files: List<FilePath>): Boolean = updates.goesBack(files)
}

internal fun trialAnswer(program: String, version: String) = "$program $version"

/**
 * Updates of a program that is one file ([program]; toolkit.packaging.SingleFile), or on a Mac one bundle.
 *
 * A new version is downloaded beside it, checked, and run once where nobody sees it ([TRIAL]), which also unpacks it, so
 * its first start is as quick as any. Only once that run said what it is does it take the program's name. The one before
 * keeps running from its own file, under another name, which is kept until the new one has run ([tidy], [goBack]).
 */
internal class DesktopUpdates(
    override val program: FilePath?,
    override val name: String = updateSystemName,
    private val trialTakes: Duration = 5.minutes,
    /** How much is asked for at a time. */
    private val piece: Int = 8 shl 20,
    private val pauses: List<Long> = listOf(500, 2_000, 5_000, 10_000),
    /** The web: an address read whole, and a part of one. */
    private val whole: (String) -> ByteArray? = { Web.get(it) },
    private val part: (String, Long, Int) -> ByteArray? = { url, from, length -> Web.part(url, from, length) },
) : UpdateSystem {
    override val today: String get() = dateToday()
    override val waits: CoroutineContext get() = offerContext

    private val file get() = checkNotNull(program)
    private val directory get() = checkNotNull(file.parent)

    /** What a program's name has to end in to be one, on Windows and for a Mac's bundle; none on Linux, where a dot in its name is only that. */
    private val ending: String get() = if (name.startsWith("windows") || ends("app")) ".${file.extension}" else ""
    private val base: String get() = file.name.removeSuffix(ending)

    private fun ends(extension: String) = file.extension.equals(extension, ignoreCase = true)

    private fun beside(what: String) = directory.resolve("$base.${processId()}.$what")

    override fun holds(file: ReleaseFile): Boolean {
        if (!ends("app")) return Disk.size(this.file) == file.size && Disk.sha256(this.file).equals(file.sha256, ignoreCase = true)
        return named(this.file, "CFBundleShortVersionString")?.let(Version::of) == file.version
    }

    override fun writable(): Boolean {
        val probe = beside("check")
        return runCatching { Disk.writeUnflushed(probe, ByteArray(0)); Disk.delete(probe) }.isSuccess
    }

    override fun read(url: String): ByteArray? = whole(url)

    override suspend fun download(url: String, file: ReleaseFile, told: (Float) -> Unit): FilePath {
        val packed = ends("app")
        val to = beside(if (packed) "download.zip" else "new$ending")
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
            if (Disk.size(to) != file.size) throw UpdateProblem("The download is not whole.".loc)
            at = 0
            while (at < file.size) {
                val bytes = Disk.read(to, at, piece)
                if (bytes.isEmpty()) break
                sha.update(bytes)
                at += bytes.size
            }
            if (hexOf(sha.digest()) != file.sha256) throw UpdateProblem("The download is not the file that was released.".loc)
            if (!packed) makeRunnable(to)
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
        throw UpdateProblem("The download stopped. Check the connection to the internet.".loc)
    }

    override suspend fun install(downloaded: FilePath, id: String, version: Version): FilePath {
        val unpacked = if (downloaded.extension == "zip") beside("unpacked") else null
        try {
            val new = if (unpacked == null) downloaded else bundleIn(downloaded, unpacked)
            tryOut(new, id, version)
            return swap(new)
        } finally {
            runCatching { Disk.delete(downloaded) }
            unpacked?.let { runCatching { removeTree(it) } }
        }
    }

    /** The one bundle in [zip], unpacked to [to] with macOS' own tool, which keeps its links and permissions, its signature still whole. */
    private fun bundleIn(zip: FilePath, to: FilePath): FilePath {
        removeTree(to)
        if (run("/usr/bin/ditto", "-x", "-k", zip.text, to.text) != 0) throw UpdateProblem("The download could not be unpacked.".loc)
        val bundle = Disk.entries(to).map { it.path }.singleOrNull { it.name.endsWith(".app") } ?: throw UpdateProblem("The download holds no program.".loc, forGood = true)
        if (run("/usr/bin/codesign", "--verify", "--deep", "--strict", bundle.text) != 0) throw UpdateProblem("The download holds no whole program.".loc, forGood = true)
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

    private suspend fun tryOut(new: FilePath, id: String, version: Version) = coroutineScope {
        val answers = Disk.temporaryDirectory("update")
        val answer = answers.resolve("answer")
        try {
            val process = ChildProcess.start(listOf(runs(new).text), directory, launcherVariables() + (TRIAL to answer.text)) ?: throw UpdateProblem("The new version does not start.".loc, forGood = true)
            process.closeInput()
            // What it prints is read, so that it never waits for that.
            launch(Dispatchers.Default) { val buffer = ByteArray(4096); while (process.read(buffer) > 0) Unit }
            launch(Dispatchers.Default) { val buffer = ByteArray(4096); while (process.readErrors(buffer) > 0) Unit }
            val since = TimeSource.Monotonic.markNow()
            try {
                while (process.exitCode == null && since.elapsedNow() < trialTakes) delay(50)
            } finally {
                if (process.exitCode == null) process.end()
            }
            val said = if (Disk.kind(answer) == FileKind.FILE) Disk.read(answer).decodeToString().trim() else ""
            if (said.substringBeforeLast(' ') != id || Version.of(said.substringAfterLast(' ')) != version) throw UpdateProblem("The new version does not start.".loc, forGood = true)
        } finally {
            runCatching { removeTree(answers) }
        }
    }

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
            throw UpdateProblem("The new version could not be put in place.".loc, cause = failed)
        }
        return before
    }

    override fun goBack(before: FilePath) {
        if (before.parent != file.parent || Disk.kind(before) == null) throw UpdateProblem("it is not there any more")
        val aside = beside("failed$ending")
        Disk.move(file, aside)
        try {
            Disk.move(before, file)
        } catch (failed: Exception) {
            Disk.move(aside, file)
            throw failed
        }
    }

    override fun tidy() {
        val left = Regex(Regex.escape(base) + "\\.\\d+\\.(prev|failed|new|download|unpacked|check)" + "(" + Regex.escape(ending) + "|\\.zip)?")
        for (entry in Disk.entries(directory)) {
            val what = left.matchEntire(entry.path.name)?.groupValues?.get(1) ?: continue
            // Another copy of the program may be at its download now.
            if (what != "prev" && what != "failed" && millisNow() - entry.modified < A_DAY) continue
            // One that still runs from its file goes another time.
            runCatching { removeTree(entry.path) }
        }
    }

    override fun start(files: List<FilePath>) = startForPerson(listOf(runs(file).text) + files.map { it.text })

    private fun removeTree(path: FilePath) {
        val stat = Disk.stat(path) ?: return
        if (stat.kind == FileKind.DIRECTORY) for (inside in Disk.list(path)) removeTree(inside.path)
        Disk.delete(path)
    }

    private companion object {
        const val A_DAY = 24 * 60 * 60 * 1000L
    }
}
