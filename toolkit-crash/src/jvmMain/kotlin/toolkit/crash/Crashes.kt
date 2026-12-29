package toolkit.crash

import java.io.PrintWriter
import java.io.StringWriter
import java.lang.management.ManagementFactory
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import toolkit.files.Install
import toolkit.files.Product

/**
 * Crash reports for every program on the toolkit: its apps, the games it exports and their tests. [install] at the
 * start of `main`, and whatever ends the process leaves a report in its directory, with no tool or system setting outside
 * it:
 *
 * - a crash in native code (a driver, a library, the program's own) is caught in the process by the native handler, which
 *   writes what happened and where, every thread's native stack, every Java thread's stack, what the program was doing
 *   ([context]) and, on Windows, a minidump a debugger opens, which a process of its own writes;
 * - a crash the JVM handles itself leaves its hs_err file, and a process killed outright leaves its breadcrumbs: the
 *   next launch gathers each into a report of its own, with what Windows Error Reporting kept of it;
 * - an exception that ends the program is reported through [exception], and [report] keeps the process as it is now
 *   without ending it, as a lost GPU device does.
 *
 * The next launch finds what the last runs left with [unseen], to show where the files are.
 */
actual object Crashes {
    /** What the program is doing, kept for the report of a crash. Written to before [install] too. */
    actual val context: CrashContext = CrashContext.inMemory()

    private var session: Session? = null
    private var gathered: List<CrashReport> = emptyList()

    /** The directory reports go to, once installed. */
    val dir: Path? get() = session?.root

    /** Whether the native handler is in place, catching crashes in native code. */
    actual val native: Boolean get() = session?.native == true

    /**
     * Installs crash reporting for the program [app] (as `editor`, `plant` or a game's name), reporting into [root]:
     * the player's cache for [app] unless `toolkit.crash.directory` names one, as tests do. Gathers what earlier runs
     * left there first. Idempotent; returns whether the native handler is in place.
     */
    actual fun install(app: String): Boolean = install(app, defaultDirectory(app))

    @Synchronized
    fun install(app: String, root: Path): Boolean {
        session?.let { return it.native }
        // Crash reporting never keeps a program from starting: where its directory cannot be written or locked (a cache
        // read-only, a share without locks), the program runs without it and says so.
        val started = runCatching {
            Files.createDirectories(root)
            gathered = runCatching { CrashGathering.gather(root) }.getOrElse { emptyList() }
            Session.start(root, app)
        }.getOrElse {
            System.err.println("crash reports: crash reports are off for this run: $root could not be used (${it.message})")
            return false
        }
        session = started
        Runtime.getRuntime().addShutdownHook(Thread(::shuttingDown, "crash reports"))
        return started.native
    }

    /**
     * Ends the run cleanly, once the program's own teardown is done (its world and GPU closed): the run is marked as
     * ended well and its directory removed, so a run that ends well leaves nothing in the player's cache. Its breadcrumbs
     * live on in memory, where a crash later in the process's end still finds them. A run that wrote its crash report
     * ([exception]) keeps it, for the next launch to show. One that never calls this is marked clean as the JVM shuts
     * down, and the next launch removes its directory, unless its program [endsItself].
     */
    @Synchronized
    actual fun ended() {
        val started = session ?: return
        context.endedCleanly = true
        runCatching { started.close() }.onFailure { System.err.println("crash reports: this run's crash directory was not removed: ${it.message}") }
    }

    /**
     * Whether the program calls [ended] before every end it means to make, so that any other is reported: a call to exit
     * before it leaves a report naming the code that called it, and a `main` that returned or failed one that says so, for
     * the next launch to show, as to the person the program just went; one the system or a person's shell asked for (a
     * logoff, Ctrl+C) leaves its report already seen, as a record. Without it, every exit made in order counts as a good end.
     */
    @Volatile
    var endsItself: Boolean = false

    /** As the JVM shuts down: marks the run as ended well, or where the program [endsItself] and has not, reports what ended it. */
    @Synchronized
    private fun shuttingDown() {
        val started = session?.takeIf { !it.closed } ?: return
        if (endsItself) reportEnding(started)
        context.endedCleanly = true
    }

    private fun reportEnding(started: Session) {
        val report = started.dir.resolve(CrashReport.REPORT)
        if (Files.exists(report)) return
        // The thread whose call to exit runs this shutdown; another that called it too waits for this one. None where the
        // JVM ends by itself, its last thread gone.
        val ending = Thread.getAllStackTraces().entries.firstOrNull { (_, frames) ->
            frames.any { it.className == "java.lang.Shutdown" && it.methodName == "exit" } && frames.any { it.className.startsWith("java.lang.ApplicationShutdownHooks") }
        }
        val frames = ending?.value.orEmpty()
        val asked = ending != null && frames.none { it.className == "java.lang.Runtime" && it.methodName == "exit" }
        val what = when {
            ending == null -> "its main returned or failed before it had closed"
            asked -> "the system or another program asked it to end (${ending.key.name.removeSuffix(" handler")}), and it had not closed"
            else -> "its own code called exit before it had closed, in ${exitCaller(frames.asList()) ?: "code unknown"}"
        }
        runCatching {
            Files.writeString(report, buildString {
                append("Crash report: ").append(if (asked) "the program was asked to end" else "the program ended itself without closing").append("\n\n")
                append("app: ").append(started.app).append('\n')
                append("time: ").append(LocalDateTime.now().format(TIME)).append('\n')
                append("process: ").append(ProcessHandle.current().pid()).append('\n')
                append("\nWhat happened: ").append(what).append('\n')
                if (ending != null && !asked) {
                    append("Thread: \"").append(ending.key.name).append("\"\n\n")
                    for (frame in frames) append("    at ").append(frame).append('\n')
                }
                append('\n').append(CrashContext.describe(context.snapshot()))
            })
            if (asked) Files.createFile(started.dir.resolve(CrashReport.SEEN))
        }.onFailure { System.err.println("crash reports: the program's end was not reported: ${it.message}") }
    }

    /**
     * The program's code that called exit, in [frames] of the thread shutting the JVM down: above that call stands whatever
     * the shutdown does at the moment, of any of Java's packages.
     */
    internal fun exitCaller(frames: List<StackTraceElement>): StackTraceElement? =
        frames.dropWhile { it.className != "java.lang.Runtime" || it.methodName != "exit" }
            .firstOrNull { !it.className.startsWith("java.lang.") && !it.className.startsWith("kotlin.system.") }

    /** Reports from earlier runs not yet shown, newest first. */
    fun unseen(): List<CrashReport> = session?.root?.let { root -> CrashReport.list(root).filter { !it.seen } } ?: gathered

    /** Reports the last launch gathered: the runs that ended badly since the one before it. */
    fun gathered(): List<CrashReport> = gathered

    actual fun exception(failure: Throwable, ends: Boolean) {
        exception(Thread.currentThread(), failure, ends)
    }

    /**
     * Reports [failure] on [thread], with [extra] lines (a console's last). One that [ends] the program is its crash
     * report, shown on the next launch; others are kept, already seen, as a record. [into] names a directory of reports
     * in place of the program's own. Returns the report's directory, or null where it could not be written.
     */
    fun exception(thread: Thread, failure: Throwable, ends: Boolean = true, extra: String? = null, into: Path? = null): Path? = runCatching {
        val started = session
        val target = when {
            into != null -> newDirectory(into, "exception")
            ends && started != null -> started.dir
            else -> newDirectory(started?.root ?: defaultDirectory(Product.id), "exception")
        }
        Files.createDirectories(target)
        val trace = StringWriter().also { failure.printStackTrace(PrintWriter(it)) }
        Files.writeString(target.resolve(CrashReport.REPORT), buildString {
            append("Crash report: ").append(if (ends) "an exception ended the program" else "an exception no one caught").append("\n\n")
            append("app: ").append(started?.app ?: "?").append('\n')
            append("time: ").append(LocalDateTime.now().format(TIME)).append('\n')
            append("process: ").append(ProcessHandle.current().pid()).append('\n')
            append("\nWhat happened: ").append(failure.javaClass.name).append(failure.message?.let { ": $it" }.orEmpty()).append('\n')
            append("Thread: \"").append(thread.name).append("\"\n\n")
            append(trace)
            append('\n').append(CrashContext.describe(context.snapshot()))
            if (extra != null) append('\n').append(extra.trimEnd()).append('\n')
        })
        Files.writeString(target.resolve(CrashReport.JAVA_THREADS), NativeCrashHandler.javaThreads())
        if (!ends || started == null || into != null) Files.createFile(target.resolve(CrashReport.SEEN))
        target
    }.getOrNull()

    /**
     * Keeps the process as it is now, for [reason], without ending it: every thread's native and Java stack and the
     * breadcrumbs, in a report of its own, shown on the next launch. As a lost GPU device
     * does, which the program may survive but should not have met. Returns its directory, or null.
     */
    fun report(reason: String, name: String = "report"): Path? = runCatching {
        val started = session ?: return null
        val target = newDirectory(started.root, name)
        Files.createDirectories(target)
        if (!(started.native && NativeCrashHandler.report(target.toString(), reason))) {
            Files.writeString(target.resolve(CrashReport.REPORT), buildString {
                append("Crash report: ").append(reason).append("\n\n")
                append("app: ").append(started.app).append('\n')
                append("time: ").append(LocalDateTime.now().format(TIME)).append('\n')
                append("process: ").append(ProcessHandle.current().pid()).append("\n\n")
                append(CrashContext.describe(context.snapshot()))
            })
            Files.writeString(target.resolve(CrashReport.JAVA_THREADS), NativeCrashHandler.javaThreads())
        }
        target
    }.getOrNull()

    actual val aborts: Long get() = if (native) NativeCrashHandler.aborts() else 0

    /** Ends the process with a crash of [kind], to see that it is reported. Needs [install]. */
    actual fun crashOnPurpose(kind: CrashKind) {
        check(native) { "the native crash handler is not installed" }
        NativeCrashHandler.crashOnPurpose(kind.code)
    }

    /**
     * Where the program [app]'s reports go: `toolkit.crash.directory` if set, else `crashes/<app>` in the home the run was
     * given of its own (toolkit.files.Product.givenHome), so a script's or a test's run, however it ends, is never shown to
     * the person as a crash of theirs, else in the apps directory
     * beside the program it was started by (the product's `apps` property, which its launcher names:
     * toolkit.files.Install), else, for a run from no install, `crashes/<app>` in the product's directory (Product.home): in plain
     * sight, never the system's temporary directory. A run that ends well leaves nothing there. A game's go with its
     * player's data ([install]'s caller names them).
     */
    fun defaultDirectory(app: String): Path {
        System.getProperty("toolkit.crash.directory")?.let { return Path.of(it) }
        val root = (Product.givenHome() ?: Install.apps() ?: Product.home()).resolve("crashes")
        return root.resolve(app.filter { it !in "\\/:*?\"<>|" }.ifBlank { Product.id })
    }

    private fun newDirectory(root: Path, name: String): Path {
        val base = "${LocalDateTime.now().format(STAMP)}-${ProcessHandle.current().pid()}-$name"
        var dir = root.resolve(base)
        var n = 2
        while (Files.exists(dir)) dir = root.resolve("$base-${n++}")
        return dir
    }

    internal val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
    internal val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    /**
     * This run's directory under [root]'s `running`: what a crash writes into, a lock held for the run's life (which tells
     * a later launch that it ended), what the run was, and the breadcrumbs mapped into memory.
     */
    internal class Session private constructor(
        val root: Path, val dir: Path, val app: String, val native: Boolean, private val lock: FileLock, private val mapped: MappedFile,
    ) {
        var closed = false
            private set

        /**
         * Moves the breadcrumbs back into memory, for this process and its native handler, unmaps their file, frees the
         * lock and removes the run's directory, then `running` and [root] where nothing else is left in them. A run that
         * wrote its report keeps its directory, which the next launch gathers.
         */
        fun close() {
            if (closed) return
            closed = true
            context.moveTo(crashMemory(CrashContext.SIZE))
            if (native) NativeCrashHandler.retarget(context.buffer)
            mapped.close()
            lock.release()
            lock.channel().close()
            if (Files.exists(dir.resolve(CrashReport.REPORT))) return
            dir.toFile().deleteRecursively()
            if (Files.exists(dir)) error("$dir is still there")
            for (empty in listOf(dir.parent, root)) runCatching { Files.deleteIfExists(empty) }
        }

        companion object {
            /** The JVM's ErrorFile option and its arguments, added to the run's session file while it is still there. */
            private fun addOptions(dir: Path) {
                val errorFile = runCatching {
                    ManagementFactory.getPlatformMXBean(com.sun.management.HotSpotDiagnosticMXBean::class.java).getVMOption("ErrorFile").value
                }.getOrNull().orEmpty()
                val arguments = ManagementFactory.getRuntimeMXBean().inputArguments.joinToString(" ")
                // Appended only, never made: a run that has already ended keeps no file.
                Files.writeString(dir.resolve(CrashGathering.SESSION), "errorFile=$errorFile\narguments=$arguments\n", StandardOpenOption.APPEND)
            }

            fun start(root: Path, app: String): Session {
                val pid = ProcessHandle.current().pid()
                val dir = root.resolve(CrashGathering.RUNNING).resolve(pid.toString())
                if (Files.exists(dir)) dir.toFile().deleteRecursively()
                Files.createDirectories(dir)
                val lock = FileChannel.open(dir.resolve(CrashGathering.LOCK), StandardOpenOption.CREATE, StandardOpenOption.WRITE).lock()
                // A start that fails leaves no run behind, which the next launch would take for one that crashed.
                try {
                    return started(root, dir, app, pid, lock)
                } catch (failure: Throwable) {
                    runCatching { lock.release(); lock.channel().close() }
                    dir.toFile().deleteRecursively()
                    throw failure
                }
            }

            private fun started(root: Path, dir: Path, app: String, pid: Long, lock: FileLock): Session {
                val info = ProcessHandle.current().info()
                Files.writeString(dir.resolve(CrashGathering.SESSION), buildString {
                    append("app=").append(app).append('\n')
                    append("pid=").append(pid).append('\n')
                    // What started it: its single-file launcher in an installed app, whose record is named by this.
                    append("parent=").append(ProcessHandle.current().parent().map { it.pid() }.orElse(0L)).append('\n')
                    // The record itself, where the launcher names it: a run given its own home has it there.
                    System.getenv(LaunchRecord.VARIABLE)?.takeIf { it.isNotBlank() }?.let { append("record=").append(it).append('\n') }
                    // The process's start, which a later launch compares with the process of that id (CrashGathering.stillRunning).
                    append("started=").append(info.startInstant().orElseGet(Instant::now)).append('\n')
                    append("java=").append(System.getProperty("java.vm.name")).append(' ').append(System.getProperty("java.runtime.version")).append('\n')
                    append("os=").append(System.getProperty("os.name")).append(' ').append(System.getProperty("os.version")).append(' ').append(System.getProperty("os.arch")).append('\n')
                    append("exe=").append(info.command().orElse("")).append('\n')
                    append("directory=").append(Path.of("").toAbsolutePath()).append('\n')
                })
                // The JVM's options, read through its management beans (some 12 ms as a program starts), added off the
                // start's thread: until they are, a report finds a crash's hs_err file where the JVM writes it by default.
                Thread.ofPlatform().daemon().name("crash reports session").start { runCatching { addOptions(dir) } }
                val mapped = FileChannel.open(dir.resolve(CrashGathering.CONTEXT), StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE).use { channel ->
                    MappedFile.map(channel, CrashContext.SIZE.toLong())
                }
                context.moveTo(BufferMemory(mapped.buffer()))
                val native = NativeCrashHandler.loaded && NativeCrashHandler.install(dir.toString(), app, context.buffer)
                return Session(root, dir, app, native, lock, mapped)
            }
        }
    }
}

/** A report a run left: its [dir], what it was, and whether it has been shown. */
class CrashReport(val dir: Path) {
    /** The report's main file, which says what happened and points to the rest. */
    val file: Path get() = dir.resolve(REPORT)

    val seen: Boolean get() = Files.exists(dir.resolve(SEEN))

    /** When the run ended, as near as is known. */
    val time: LocalDateTime by lazy {
        val modified = runCatching { Files.getLastModifiedTime(if (Files.exists(file)) file else dir).toInstant() }.getOrElse { Instant.now() }
        LocalDateTime.ofInstant(modified, ZoneId.systemDefault())
    }

    private val lines: List<String> by lazy { text().lines() }

    /** The report's text; a byte that is not UTF-8 reads as a replacement character, so one bad line hides nothing. */
    fun text(): String = text(REPORT)

    /** The text of its file [name], as [REPORT] or [JAVA_THREADS], read as [text] is; empty where it has none. */
    fun text(name: String): String = runCatching { String(Files.readAllBytes(dir.resolve(name)), Charsets.UTF_8) }.getOrElse { "" }

    /** The program, as installed (`editor`, a game's name). */
    val app: String get() = lines.firstOrNull { it.startsWith("app: ") }?.removePrefix("app: ") ?: "?"

    /** One line on what happened. */
    val summary: String
        get() = lines.firstOrNull { it.startsWith("What happened: ") }?.removePrefix("What happened: ")
            ?: lines.firstOrNull()?.removePrefix("Crash report: ")
            ?: "no report was written"

    /** The files it holds, the report first. */
    val files: List<Path> get() = runCatching { Files.list(dir).use { s -> s.filter { it.fileName.toString() != SEEN }.sorted(compareBy { if (it.fileName.toString() == REPORT) 0 else 1 }).toList() } }.getOrElse { emptyList() }

    /** Marks it shown, so the next launch does not show it again. */
    fun markSeen() {
        runCatching { Files.createFile(dir.resolve(SEEN)) }
    }

    override fun toString(): String = "$dir: $summary"

    companion object {
        const val REPORT = "report.txt"
        const val JAVA_THREADS = "java-threads.txt"
        const val HS_ERR = "hs_err.log"

        /** The process as it crashed, for a debugger: on Windows, where a crash in native code ended the run. */
        const val MINIDUMP = "minidump.dmp"
        internal const val SEEN = ".seen"

        /** Every report under [root], newest first. */
        fun list(root: Path): List<CrashReport> = runCatching {
            Files.list(root).use { s ->
                s.filter { Files.isDirectory(it) && it.fileName.toString() != CrashGathering.RUNNING && Files.exists(it.resolve(REPORT)) }.toList()
            }.map(::CrashReport).sortedByDescending { it.dir.fileName.toString() }
        }.getOrElse { emptyList() }
    }
}
