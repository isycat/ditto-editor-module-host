package toolkit.crash

import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * What earlier runs left: each run's directory under `running`, whose lock the run held for its life. A directory whose lock
 * is free belongs to a run that ended. One that ended cleanly, with no report, is removed; every other one becomes a
 * report of its own, with what the JVM (its hs_err file), Windows Error Reporting and the program's single-file launcher
 * kept of the same end.
 */
internal object CrashGathering {
    const val RUNNING = "running"
    const val LOCK = "session.lock"
    const val SESSION = "session.txt"
    const val CONTEXT = "context.bin"

    /** Gathers every ended run under [root] into a report; returns the new reports, newest first. */
    fun gather(root: Path, now: Instant = Instant.now()): List<CrashReport> {
        val running = root.resolve(RUNNING)
        if (!Files.isDirectory(running)) return emptyList()
        val runs = Files.list(running).use { s -> s.filter { Files.isDirectory(it) }.toList() }
        return runs.mapNotNull { runCatching { gatherRun(root, it, now) }.getOrNull() }.sortedByDescending { it.dir.fileName.toString() }
    }

    private fun gatherRun(root: Path, run: Path, now: Instant): CrashReport? {
        if (!ended(run)) return null
        val session = readSession(run)
        if (stillRunning(session)) return null
        val breadcrumbs = runCatching { Files.readAllBytes(run.resolve(CONTEXT)) }.getOrNull()
        val clean = breadcrumbs != null && CrashContext.endedCleanly(breadcrumbs)
        val reported = Files.exists(run.resolve(CrashReport.REPORT))
        val pid = session["pid"]?.toLongOrNull() ?: run.fileName.toString().toLongOrNull() ?: 0L
        val started = session["started"]?.let { runCatching { Instant.parse(it) }.getOrNull() }
        val hsErrFound = findHsErr(root, session, pid, started)
        // A run that ended cleanly, with no report and no hs_err of its own, ended well: a crash during its shutdown,
        // after it was marked clean, still left its hs_err.
        if (clean && !reported && hsErrFound == null) {
            run.toFile().deleteRecursively()
            return null
        }
        val launcher = LauncherRecord.of(session)
        // The breadcrumbs' file is written through memory, which leaves its time that of the start: the launcher, which
        // outlived the run, wrote when it ended.
        val lastAlive = launcher?.ended ?: sequenceOf(CrashReport.REPORT, CONTEXT, SESSION).map(run::resolve).firstOrNull(Files::exists)
            ?.let { Files.getLastModifiedTime(it).toInstant() } ?: now
        var target = root.resolve("${LocalDateTime.ofInstant(lastAlive, ZoneId.systemDefault()).format(Crashes.STAMP)}-$pid-crash")
        var n = 2
        while (Files.exists(target)) target = root.resolve("${target.fileName}-${n++}")
        Files.move(run, target, StandardCopyOption.ATOMIC_MOVE)
        try {
            writeGathered(target, session, breadcrumbs, clean, reported, pid, started, hsErrFound, launcher, lastAlive, now)
        } finally {
            // Whatever failed on the way, the run is shown: a directory with no report is listed as none.
            val report = target.resolve(CrashReport.REPORT)
            if (!Files.exists(report)) runCatching {
                Files.writeString(report, "Crash report: the process ended without saying why\n\napp: ${session["app"] ?: "?"}\nprocess: $pid\n")
            }
        }
        return CrashReport(target)
    }

    private fun writeGathered(
        target: Path, session: Map<String, String>, breadcrumbs: ByteArray?, clean: Boolean, reported: Boolean, pid: Long,
        started: Instant?, hsErrFound: Path?, launcher: LauncherRecord?, lastAlive: Instant, now: Instant,
    ) {
        Files.deleteIfExists(target.resolve(LOCK))
        Files.deleteIfExists(target.resolve(CONTEXT))

        val notes = StringBuilder()
        val hsErr = hsErrFound?.let { found ->
            val copy = target.resolve(CrashReport.HS_ERR)
            runCatching { Files.move(found, copy, StandardCopyOption.REPLACE_EXISTING) }.recoverCatching { Files.copy(found, copy, StandardCopyOption.REPLACE_EXISTING) }
            copy.takeIf(Files::exists)
        }
        val windows = WindowsErrorReports.find(session["exe"].orEmpty(), pid, started ?: lastAlive.minusSeconds(86400), now)?.let { found ->
            runCatching { Files.copy(found.file, target.resolve("windows-error-report.wer"), StandardCopyOption.REPLACE_EXISTING) }
            found
        }
        if (hsErr != null) notes.append("The JVM's own report of it is in ${CrashReport.HS_ERR}:\n").append(HsErr.summary(hsErr)).append('\n')
        if (windows != null) notes.append("Windows Error Reporting saw it as:\n").append(windows.describe()).append('\n')

        launcher?.moveTo(target)?.let { notes.append(it) }

        val report = target.resolve(CrashReport.REPORT)
        if (reported) {
            if (notes.isNotEmpty()) Files.writeString(report, "\n$notes", StandardOpenOption.APPEND)
        } else {
            Files.writeString(report, buildString {
                val how = when {
                    clean -> "the program crashed as it ended"
                    hsErr != null -> "the JVM caught a crash"
                    windows != null -> "the process crashed where no handler in it could run"
                    else -> "the process ended without saying why"
                }
                append("Crash report: ").append(how).append("\n\n")
                append("app: ").append(session["app"] ?: "?").append('\n')
                append("time: ").append(LocalDateTime.ofInstant(lastAlive, ZoneId.systemDefault()).format(Crashes.TIME)).append(if (launcher?.ended != null) "\n" else " (its last sign of life)\n")
                append("process: ").append(pid).append(" (").append(session["exe"].orEmpty()).append(")\n")
                append("started: ").append(started?.let { LocalDateTime.ofInstant(it, ZoneId.systemDefault()).format(Crashes.TIME) } ?: "?").append('\n')
                append("\nWhat happened: ").append(
                    when {
                        hsErr != null -> HsErr.oneLine(hsErr)
                        windows != null -> windows.oneLine()
                        launcher?.how != null -> "the process ended without running its shutdown: ${launcher.how}"
                        else -> "the process ended without running its shutdown: it was killed, ran out of memory, or failed where no handler could run"
                    },
                ).append('\n')
                if (notes.isNotEmpty()) append('\n').append(notes)
                if (breadcrumbs != null) append('\n').append(CrashContext.describe(CrashContext.read(breadcrumbs)))
                append("\nThe run: ").append(target.resolve(SESSION).fileName).append('\n')
            })
        }
    }

    /**
     * Whether the run in [run] has ended: its lock is free, which its process held until it ended. A directory with no lock
     * yet is a run starting now, unless its process is gone.
     */
    private fun ended(run: Path): Boolean {
        val lock = run.resolve(LOCK)
        if (!Files.exists(lock)) {
            val pid = run.fileName.toString().toLongOrNull() ?: return true
            return !ProcessHandle.of(pid).map { it.isAlive }.orElse(false)
        }
        return runCatching {
            FileChannel.open(lock, StandardOpenOption.WRITE).use { channel -> channel.tryLock()?.let { it.release(); true } ?: false }
        }.getOrDefault(false)
    }

    /**
     * Whether the process [session] was written by is still running, whatever its lock says: one by its id that started
     * when it did (a process's id is used again once it ends, its start time never). A run whose lock was let go while
     * its process went on is never taken for one that ended, so no live process is ever reported as crashed.
     */
    internal fun stillRunning(session: Map<String, String>): Boolean {
        val pid = session["pid"]?.toLongOrNull() ?: return false
        val started = session["started"]?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return false
        val process = ProcessHandle.of(pid).orElse(null)?.takeIf { it.isAlive } ?: return false
        val since = process.info().startInstant().orElse(null) ?: return false
        return java.time.Duration.between(started, since).abs() <= SAME_START
    }

    /** How far apart the JVM's start and its process's may be said to be, and still be one process's. */
    private val SAME_START = java.time.Duration.ofSeconds(5)

    private fun readSession(run: Path): Map<String, String> = runCatching {
        Files.readAllLines(run.resolve(SESSION)).mapNotNull { line -> line.indexOf('=').takeIf { it > 0 }?.let { line.substring(0, it) to line.substring(it + 1) } }.toMap()
    }.getOrElse { emptyMap() }

    /**
     * The JVM's hs_err file for [pid]: where its ErrorFile option put it, else its working directory, the temporary directory
     * or [root]; written since the run [started], so an older run's under a process id used again is not taken for it.
     */
    private fun findHsErr(root: Path, session: Map<String, String>, pid: Long, started: Instant?): Path? {
        val name = "hs_err_pid$pid.log"
        val places = buildList {
            session["errorFile"]?.takeIf { it.isNotBlank() }?.let { option ->
                runCatching { Path.of(option.replace("%p", pid.toString())) }.getOrNull()?.let { file ->
                    add(if (file.isAbsolute) file else session["directory"]?.let { Path.of(it).resolve(file) } ?: file)
                }
            }
            session["directory"]?.let { add(Path.of(it).resolve(name)) }
            add(Path.of(System.getProperty("java.io.tmpdir")).resolve(name))
            add(root.resolve(name))
        }
        return places.firstOrNull { file ->
            runCatching { Files.isRegularFile(file) && (started == null || !Files.getLastModifiedTime(file).toInstant().isBefore(started)) }.getOrDefault(false)
        }
    }
}

/**
 * What an installed program's single-file launcher (toolkit-single-native) kept of a run in `apps/launches/<name>`, where
 * it also has the JVM put its hs_err file: [file], how the run ended, and what the run wrote to its standard error.
 */
internal class LauncherRecord private constructor(private val file: Path, private val errors: Path, private val lines: List<String>) {
    /** How it ended, as the system numbers it; null where the launcher ended first, and saw no end. */
    val how: String? = lines.firstOrNull { it.startsWith("exit code") || it.startsWith("ended by") }

    /** When the launcher saw it end. */
    val ended: Instant? = how?.let { runCatching { Files.getLastModifiedTime(file).toInstant() }.getOrNull() }

    /** Moves both into the report's directory [target]; returns what they say, for the report. */
    fun moveTo(target: Path): String = buildString {
        append("Its launcher's record of it:\n")
        for (line in lines) append("  ").append(line).append('\n')
        runCatching { Files.move(file, target.resolve("launcher.txt"), StandardCopyOption.REPLACE_EXISTING) }
        val said = target.resolve("stderr.txt")
        if (runCatching { Files.move(errors, said, StandardCopyOption.REPLACE_EXISTING) }.isFailure) return@buildString
        val last = runCatching { String(Files.readAllBytes(said), Charsets.UTF_8).trimEnd().lines().takeLast(LAST_LINES) }.getOrElse { emptyList() }
        append("The last it wrote to its standard error (stderr.txt):\n")
        for (line in last) append("  ").append(line).append('\n')
    }

    companion object {
        private const val LAST_LINES = 40

        /** The environment variable the launcher names the run's record to the app by. */
        const val VARIABLE = "TOOLKIT_LAUNCH_RECORD"

        /** The record of the run [session] tells of, by its launcher's process and its own; null where it has none. */
        fun of(session: Map<String, String>): LauncherRecord? = runCatching {
            val parent = session["parent"]?.toLongOrNull() ?: return null
            // Named by the launcher, or absolutely by its options; a program started otherwise has neither.
            val file = session["record"]?.let { Path.of(it) }
                ?: session["errorFile"]?.takeIf { it.isNotBlank() }?.let { Path.of(it) }?.takeIf { it.isAbsolute }?.parent?.normalize()?.resolve("$parent.txt")
                ?: return null
            if (!Files.isRegularFile(file)) return null
            val lines = String(Files.readAllBytes(file), Charsets.UTF_8).lines().map { it.trimEnd() }.filter { it.isNotEmpty() }
            // Another launch's, whose launcher was given the same process id, is left to it.
            if ("app process: ${session["pid"]}" !in lines) return null
            LauncherRecord(file, file.resolveSibling("$parent.stderr.txt"), lines)
        }.getOrNull()
    }
}

/** Reading the JVM's hs_err files. */
internal object HsErr {
    /** Its first lines, which say what the JVM caught and where, and the crashing thread's stacks. */
    fun summary(file: Path): String = runCatching {
        val lines = Files.readAllLines(file, Charsets.ISO_8859_1)
        buildString {
            for (line in lines.takeWhile { it.startsWith("#") }) if (line.trim('#', ' ').isNotEmpty()) append("  ").append(line).append('\n')
            for (heading in listOf("Native frames:", "Java frames:")) {
                val at = lines.indexOfFirst { it.startsWith(heading) }
                if (at < 0) continue
                append("  ").append(heading).append('\n')
                for (line in lines.drop(at + 1).takeWhile { it.isNotBlank() }.take(40)) append("    ").append(line).append('\n')
            }
        }
    }.getOrElse { "  (could not be read)\n" }

    /** What the JVM caught, in one line. */
    fun oneLine(file: Path): String = runCatching {
        val lines = Files.readAllLines(file, Charsets.ISO_8859_1).takeWhile { it.startsWith("#") }
        val what = lines.firstOrNull { it.startsWith("#  ") && it.trim('#', ' ').isNotEmpty() }?.trim('#', ' ')
        val frame = lines.indexOfFirst { it.contains("Problematic frame:") }.takeIf { it >= 0 }?.let { lines.getOrNull(it + 1)?.trim('#', ' ') }
        listOfNotNull(what, frame?.let { "in $it" }).joinToString(", ").ifEmpty { "see ${CrashReport.HS_ERR}" }
    }.getOrElse { "see ${CrashReport.HS_ERR}" }
}

/**
 * What Windows Error Reporting kept of a crash, read from the person's own report archive (nothing is changed): the
 * faulting module, exception code and offset, for a crash no handler in the process could see (a fail-fast, a broken
 * stack).
 */
internal class WindowsErrorReports private constructor(val file: Path, private val fields: Map<String, String>) {
    private val signature: List<Pair<String, String>>
        get() = (0 until 16).mapNotNull { i -> fields["Sig[$i].Name"]?.let { it to fields["Sig[$i].Value"].orEmpty() } }

    fun describe(): String = signature.joinToString("") { (name, value) -> "  $name: $value\n" }

    fun oneLine(): String {
        val map = signature.toMap()
        val code = map["Exception Code"]
        val module = map["Fault Module Name"]
        val offset = map["Exception Offset"]
        return listOfNotNull(code?.let { "exception 0x$it" }, module?.let { "in $it" }, offset?.let { "at offset 0x$it" }).joinToString(" ")
            .ifEmpty { "see windows-error-report.wer" }
    }

    companion object {
        /** The report of [exe] as process [pid], made between [from] and [until]; null if there is none, or off Windows. */
        fun find(exe: String, pid: Long, from: Instant, until: Instant): WindowsErrorReports? {
            if (!System.getProperty("os.name").lowercase().startsWith("windows") || exe.isBlank()) return null
            val bases = listOfNotNull(System.getenv("LOCALAPPDATA"), System.getenv("ProgramData"))
                .flatMap { base -> listOf("ReportArchive", "ReportQueue").map { Path.of(base, "Microsoft", "Windows", "WER", it) } }
            val candidates = bases.filter { Files.isDirectory(it) }.flatMap { base ->
                runCatching { Files.list(base).use { s -> s.filter { it.fileName.toString().startsWith("AppCrash_") }.toList() } }.getOrElse { emptyList() }
            }.mapNotNull { dir ->
                val file = dir.resolve("Report.wer")
                val modified = runCatching { Files.getLastModifiedTime(file).toInstant() }.getOrNull() ?: return@mapNotNull null
                if (modified < from || modified > until.plusSeconds(60)) return@mapNotNull null
                val fields = runCatching { parse(Files.readAllBytes(file)) }.getOrNull() ?: return@mapNotNull null
                if (!fields["AppPath"].equals(exe, ignoreCase = true)) return@mapNotNull null
                WindowsErrorReports(file, fields)
            }
            // Its session's first field is the process's id: exact where it is there.
            val hex = "%08x".format(pid)
            return candidates.firstOrNull { it.fields["AppSessionGuid"]?.lowercase()?.startsWith(hex) == true }
                ?: candidates.singleOrNull()
        }

        private fun parse(bytes: ByteArray): Map<String, String> {
            val text = if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            else String(bytes, Charsets.UTF_8)
            return text.lineSequence().mapNotNull { line -> line.indexOf('=').takeIf { it > 0 }?.let { line.substring(0, it).trim() to line.substring(it + 1).trim() } }.toMap()
        }
    }
}
