@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.experimental.ExperimentalNativeApi::class)

package toolkit.crash

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.runBlocking
import toolkit.crash.handler.toolkit_crash_aborts
import toolkit.crash.handler.toolkit_crash_install
import toolkit.crash.handler.toolkit_crash_on_purpose
import toolkit.crash.handler.toolkit_crash_report
import toolkit.crash.handler.toolkit_crash_retarget
import toolkit.crash.handler.toolkit_crash_tell
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.NativeFileStore
import toolkit.files.Product
import toolkit.files.programDirectory
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.cinterop.convert
import kotlinx.cinterop.toLong

/**
 * Crash reports in a native program: the handler (crash.c, linked in) catches a crash in the process and writes what
 * happened, every thread's native stack and the breadcrumbs into the run's directory, and on Windows has another process write a
 * minidump beside them; an exception no code catches is
 * reported before the runtime ends the process; a process killed outright leaves its breadcrumbs, mapped into a file,
 * which the next launch gathers. The run's directory is the JVM's layout (`running/<pid>`: `session.lock`,
 * `session.txt`, `context.bin`), and a run that ends well ([ended]) leaves nothing.
 */
actual object Crashes {
    actual val context: CrashContext = CrashContext.inMemory()

    private val lock = SynchronizedObject()
    private var session: Session? = null
    private var gathered: List<FilePath> = emptyList()

    actual val native: Boolean get() = session?.native == true

    /** The directory reports go to, once installed. */
    val directory: FilePath? get() = session?.root

    /** The reports the last launch gathered, newest first: each a directory with its `report.txt`. */
    fun gathered(): List<FilePath> = gathered

    /** The reports not shown yet, newest first: what the last launch gathered, and what runs kept as they went on ([report]). */
    fun unseen(): List<FilePath> = runCatching {
        val root = session?.root ?: return gathered
        now { entries(root) }.filter { it.kind == FileKind.DIRECTORY && it.path.name != RUNNING }.map { it.path }
            .filter { now { kind(it.resolve(REPORT)) != null && kind(it.resolve(SEEN)) == null } }
            .sortedByDescending { it.name }
    }.getOrDefault(gathered)

    /** What [report], one of [unseen], says; empty where it cannot be read. */
    fun text(report: FilePath): String = runCatching { now { read(report.resolve(REPORT)) }.decodeToString() }.getOrDefault("")

    /** Marks [report] shown, so no later start shows it, the JVM's program's of the same directory included. */
    fun markSeen(report: FilePath) {
        runCatching { write(report.resolve(SEEN), "") }
    }

    actual fun install(app: String): Boolean = install(app, defaultDirectory(app))

    /** Installs crash reporting for [app] into [root] (as tests name a directory of their own). */
    fun install(app: String, root: FilePath): Boolean = synchronized(lock) {
        session?.let { return it.native }
        val started = runCatching {
            now { makeDirectories(root) }
            gathered = runCatching { gather(root) }.getOrElse { emptyList() }
            Session.start(root, app)
        }.getOrElse {
            eprintln("crash reports: crash reports are off for this run: ${root.text} could not be used (${it.message})")
            return false
        }
        session = started
        // An exception no code caught: reported, then the runtime ends the process, which the handler adds to the report.
        // One a coroutine failed with ends nothing: kept as a record, the first few of a run.
        val before = setUnhandledExceptionHook(null)
        setUnhandledExceptionHook { failure ->
            val ends = failure === ending.value || !ofCoroutine(failure)
            if (ends || kept.incrementAndGet() <= KEPT) exception(failure, ends)
            before?.invoke(failure)
        }
        started.native
    }

    private val ending = kotlin.concurrent.AtomicReference<Throwable?>(null)

    /** Says that the program ends with [failure], though a coroutine failed with it, before the runtime is told of it: its report is the run's then. */
    fun ends(failure: Throwable) {
        ending.value = failure
    }

    /** The exceptions this run lived on after, so far. */
    private val kept = kotlin.concurrent.AtomicInt(0)

    /**
     * Whether a coroutine nobody waits for failed with it, which the runtime is told of and goes on after: kotlinx.coroutines
     * then says which, in an error added to it.
     */
    private fun ofCoroutine(failure: Throwable) = failure.suppressedExceptions.any { it::class.simpleName == "DiagnosticCoroutineContextException" }

    /**
     * Says each crash of this run in one line at the end of [log] too, the program's log, as the handler writes its report:
     * what happened, where, and the directory its report is in. A log that stops short then says why. Once installed.
     */
    fun tell(log: FilePath): Unit = synchronized(lock) {
        val started = session ?: return
        if (started.native) toolkit_crash_tell(log.text, started.root.text)
    }

    actual fun ended(): Unit = synchronized(lock) {
        val started = session ?: return
        context.endedCleanly = true
        runCatching { started.close() }.onFailure { eprintln("crash reports: this run's crash directory was not removed: ${it.message}") }
    }

    actual fun exception(failure: Throwable, ends: Boolean) {
        runCatching {
            val started = session
            val target = when {
                ends && started != null -> started.dir
                else -> newDirectory(started?.root ?: defaultDirectory(Product.id), "exception")
            }
            now { makeDirectories(target) }
            write(target.resolve(REPORT), buildString {
                append("Crash report: ").append(if (ends) "an exception ended the program" else "an exception no one caught").append("\n\n")
                append("app: ").append(started?.app ?: "?").append('\n')
                append("time: ").append(localTime().second).append('\n')
                append("process: ").append(processId()).append('\n')
                append("\nWhat happened: ").append(failure::class.qualifiedName ?: "an exception").append(failure.message?.let { ": $it" }.orEmpty()).append('\n')
                append('\n').append(failure.stackTraceToString())
                append('\n').append(CrashContext.describe(context.snapshot()))
            })
            if (!ends || started == null) write(target.resolve(SEEN), "")
        }
    }

    /**
     * Keeps the process as it is now, for [reason], without ending it: every thread's native stack and the breadcrumbs,
     * in a report of its own, shown on the next launch. As a lost graphics device does, which the
     * program may survive but should not have met. Returns its directory, or null where none was kept.
     */
    fun report(reason: String, name: String = "report"): FilePath? = runCatching {
        val started = session ?: return null
        val target = newDirectory(started.root, name)
        now { makeDirectories(target) }
        if (!started.native || toolkit_crash_report(target.text, reason) != 1 || now { kind(target.resolve(REPORT)) } == null) {
            write(target.resolve(REPORT), buildString {
                append("Crash report: ").append(reason).append("\n\n")
                append("app: ").append(started.app).append('\n')
                append("time: ").append(localTime().second).append('\n')
                append("process: ").append(processId()).append("\n\n")
                append(CrashContext.describe(context.snapshot()))
            })
        }
        target
    }.getOrNull()

    actual val aborts: Long get() = toolkit_crash_aborts().toLong()

    actual fun crashOnPurpose(kind: CrashKind) {
        check(native) { "the native crash handler is not installed" }
        toolkit_crash_on_purpose(kind.code)
    }

    /**
     * Where the program [app]'s reports go: the directory `TOOLKIT_CRASH_DIRECTORY` names (tests), else `crashes/<app>` in
     * the product's directory ([Product.home], `~/.<id>`), in plain sight, never the system's temporary directory. A run
     * that ends well leaves nothing there.
     */
    fun defaultDirectory(app: String): FilePath {
        environment("TOOLKIT_CRASH_DIRECTORY")?.takeIf { it.isNotBlank() }?.let { return FilePath.of(it) }
        return Product.home().resolve("crashes").resolve(app.filter { it !in "\\/:*?\"<>|" }.ifBlank { Product.id })
    }

    private fun newDirectory(root: FilePath, name: String): FilePath {
        val base = "${localTime().first}-${processId()}-$name"
        var dir = root.resolve(base)
        var n = 2
        while (now { kind(dir) } != null) dir = root.resolve("$base-${n++}")
        return dir
    }

    /** A run of this process: its directory, held by its lock, and its breadcrumbs' file mapped into memory. */
    private class Session(val root: FilePath, val dir: FilePath, val app: String, val native: Boolean, private val lock: Long, private val mapped: PointerMemory) {
        private var closed = false

        /**
         * Moves the breadcrumbs back into memory, unmaps their file, frees the lock and removes the run's directory. A run
         * that wrote its report keeps its directory, which the next launch gathers.
         */
        fun close() {
            if (closed) return
            closed = true
            val memory = crashMemory(CrashContext.SIZE) as PointerMemory
            context.moveTo(memory)
            if (native) toolkit_crash_retarget(memory.bytes, CrashContext.SIZE.convert())
            unmapFile(mapped.at, mapped.size)
            releaseLock(lock)
            if (now { kind(dir.resolve(REPORT)) } != null) return
            deleteAll(dir)
            for (empty in listOf(dir.parent!!, root)) runCatching { if (now { entries(empty) }.isEmpty()) now { delete(empty) } }
        }

        companion object {
            fun start(root: FilePath, app: String): Session {
                val pid = processId()
                val dir = root.resolve(RUNNING).resolve(pid.toString())
                if (now { kind(dir) } != null) deleteAll(dir)
                now { makeDirectories(dir) }
                val lock = holdLock(dir.resolve(LOCK).text) ?: error("its lock is held")
                // A start that fails leaves no run behind, which the next launch would take for one that crashed.
                try {
                    write(dir.resolve(SESSION), buildString {
                        append("app=").append(app).append('\n')
                        append("pid=").append(pid).append('\n')
                        // Its single-file launcher's record of this run, where one started it (LaunchRecord).
                        environment(LaunchRecord.VARIABLE)?.takeIf { it.isNotBlank() }?.let { append("record=").append(it).append('\n') }
                        append("started=").append(localTime().second).append('\n')
                        append("os=").append(systemName()).append('\n')
                        append("exe=").append(programDirectory()?.text.orEmpty()).append('\n')
                    })
                    val file = mapFile(dir.resolve(CONTEXT).text, CrashContext.SIZE) ?: error("its breadcrumbs' file could not be mapped")
                    val mapped = PointerMemory(file, CrashContext.SIZE)
                    context.moveTo(mapped)
                    val native = toolkit_crash_install(dir.text, app, mapped.bytes, CrashContext.SIZE.convert()) == 1
                    return Session(root, dir, app, native, lock, mapped)
                } catch (failure: Throwable) {
                    releaseLock(lock)
                    deleteAll(dir)
                    throw failure
                }
            }
        }
    }

    /**
     * What earlier runs left under [root]'s `running`: each run whose lock is free ended. One that ended cleanly, with no
     * report, is removed; every other one becomes a report of its own, named for its last sign of life. Newest first.
     */
    internal fun gather(root: FilePath): List<FilePath> {
        val running = root.resolve(RUNNING)
        if (now { kind(running) } != FileKind.DIRECTORY) return emptyList()
        return now { entries(running) }.filter { it.kind == FileKind.DIRECTORY }
            .mapNotNull { runCatching { gatherRun(root, it.path) }.getOrNull() }
            .sortedByDescending { it.name }
    }

    private fun gatherRun(root: FilePath, run: FilePath): FilePath? {
        val lockFile = run.resolve(LOCK)
        val pid = run.name.toLongOrNull() ?: 0L
        val ended = if (now { kind(lockFile) } != null) lockFree(lockFile.text) else !processAlive(pid)
        if (!ended) return null
        val session = runCatching { now { read(run.resolve(SESSION)) }.decodeToString() }.getOrDefault("").lines()
            .mapNotNull { line -> line.indexOf('=').takeIf { it > 0 }?.let { line.substring(0, it) to line.substring(it + 1) } }.toMap()
        val breadcrumbs = runCatching { now { read(run.resolve(CONTEXT)) } }.getOrNull()
        val clean = breadcrumbs != null && CrashContext.endedCleanly(breadcrumbs)
        val reported = now { kind(run.resolve(REPORT)) } != null
        if (clean && !reported) {
            deleteAll(run)
            return null
        }
        val recordFile = session["record"]?.let(FilePath::of)
        val record = recordFile?.let { file -> runCatching { LaunchRecord.of(now { read(file) }.decodeToString(), pid) }.getOrNull() }
        // The launcher outlived the run, and wrote its record as it ended.
        val seenToEnd = if (record?.how != null) runCatching { now { modified(recordFile) } }.getOrNull() else null
        // The breadcrumbs say themselves when they were last written: on Windows their file keeps the time of the start.
        val lastAlive = seenToEnd ?: now { modified(run.resolve(REPORT)) } ?: breadcrumbs?.let(CrashContext::lastWritten)
            ?: listOf(CONTEXT, SESSION).firstNotNullOfOrNull { now { modified(run.resolve(it)) } }
        val stamp = localTime(lastAlive)
        var target = root.resolve("${stamp.first}-$pid-crash")
        var n = 2
        while (now { kind(target) } != null) target = root.resolve("${stamp.first}-$pid-crash-${n++}")
        now { move(run, target) }
        now { delete(target.resolve(LOCK)) }
        now { delete(target.resolve(CONTEXT)) }
        val launcher = record?.let {
            runCatching { now { move(recordFile, target.resolve(LaunchRecord.FILE)) } }
            val said = target.resolve(LaunchRecord.ERRORS)
            val kept = runCatching { now { move(recordFile.parent!!.resolve(LaunchRecord.errorsBeside(recordFile.name)), said) } }.isSuccess
            it.describe(if (kept) runCatching { now { read(said) }.decodeToString() }.getOrDefault("") else null)
        }
        if (!reported) {
            write(target.resolve(REPORT), buildString {
                append("Crash report: ").append(if (clean) "the program crashed as it ended" else "the process ended without saying why").append("\n\n")
                append("app: ").append(session["app"] ?: "?").append('\n')
                append("time: ").append(stamp.second).append(if (seenToEnd != null) "\n" else " (its last sign of life)\n")
                append("process: ").append(pid).append(" (").append(session["exe"].orEmpty()).append(")\n")
                append("started: ").append(session["started"] ?: "?").append('\n')
                append("\nWhat happened: the process ended without running its shutdown: ")
                append(record?.how ?: "it was killed, ran out of memory, or failed where no handler could run").append('\n')
                if (launcher != null) append('\n').append(launcher)
                if (breadcrumbs != null) append('\n').append(CrashContext.describe(CrashContext.read(breadcrumbs)))
                append("\nThe run: ").append(SESSION).append('\n')
            })
        } else if (launcher != null) {
            val report = target.resolve(REPORT)
            runCatching { write(report, now { read(report) }.decodeToString() + "\n" + launcher) }
        }
        return target
    }

    /** The system's files, called on this thread: crash reporting runs as a program starts and as it ends, never waits on another. */
    private val files = NativeFileStore(EmptyCoroutineContext)

    private fun <T> now(call: suspend toolkit.files.FileStore.() -> T): T = runBlocking { files.call() }

    private fun write(file: FilePath, text: String) = now { write(file, text.encodeToByteArray()) }

    private fun deleteAll(path: FilePath) {
        if (now { kind(path) } == FileKind.DIRECTORY) for (entry in now { entries(path) }) deleteAll(entry.path)
        now { delete(path) }
    }

    private fun eprintln(text: String) {
        platform.posix.fprintf(platform.posix.stderr, "%s\n", text)
    }

    /** How many exceptions a run lives on after it keeps: one thrown at every frame would fill the disk. */
    private const val KEPT = 5

    internal const val RUNNING = "running"
    internal const val LOCK = "session.lock"
    internal const val SESSION = "session.txt"
    internal const val CONTEXT = "context.bin"
    internal const val REPORT = "report.txt"
    internal const val SEEN = ".seen"
}
