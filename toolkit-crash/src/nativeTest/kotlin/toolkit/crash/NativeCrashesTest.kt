package toolkit.crash

import kotlinx.coroutines.runBlocking
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.systemFiles
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * A native program's crash reports, each made by a run of this test program of its own ([CrashChild]), as a program on
 * the toolkit installs crash reporting, keeps breadcrumbs and then ends as [CrashChild] is told.
 */
class NativeCrashesTest {
    private val root: FilePath = runBlocking { systemFiles.temporaryDirectory("toolkit-crash") }

    @AfterTest
    fun cleanUp() = runBlocking { deleteAll(root) }

    @Test
    fun aCrashInNativeCodeIsReportedWithTheBreadcrumbs() {
        val pid = run("null-write")
        val report = text(root.resolve("running/$pid/report.txt"))
        assertTrue("Crash report: the process crashed" in report, report)
        assertTrue("What happened: " in report, report)
        assertTrue("open requested: README.md" in report, report)
        val gathered = Crashes.gather(root).single()
        assertTrue(gathered.name.endsWith("-$pid-crash"), gathered.text)
        assertEquals(report, text(gathered.resolve("report.txt")))
        assertEquals(null, kind(root.resolve("running/$pid")))
    }

    @Test
    fun aCrashIsSaidInTheProgramsLogToo() {
        run("null-write")
        val log = text(root.resolve(CrashChild.LOG))
        assertTrue(log.startsWith("logged before the crash\n"), log)
        val said = log.lines()[1]
        assertTrue(Regex("""\d{4}-\d\d-\d\d \d\d:\d\d:\d\d\.\d{3} ERROR the program crashed: .+ at .+; its report is in .+""").matches(said), said)
        assertTrue(said.endsWith("its report is in ${root.text}"), said)
    }

    @Test
    fun aCallIntoNothingIsReportedAsOne() {
        val pid = run("null-call")
        val report = text(root.resolve("running/$pid/report.txt"))
        assertTrue("A call into memory that holds no code" in report || "EXCEPTION_ACCESS_VIOLATION" in report || "access violation" in report, report)
    }

    @Test
    fun anExceptionNoCodeCaughtIsReportedThenTheEnd() {
        val pid = run("exception")
        val report = text(root.resolve("running/$pid/report.txt"))
        assertTrue("Crash report: an exception ended the program" in report, report)
        assertTrue("IllegalStateException: on purpose" in report, report)
        assertTrue("open requested: README.md" in report, report)
        // The runtime ends the process after, which the handler adds to the same report.
        assertTrue("Then the native crash handler saw: " in report, report)
    }

    @Test
    fun aRunKilledOutrightIsGatheredWithItsBreadcrumbs() {
        val pid = run("exit")
        val gathered = Crashes.gather(root).single()
        val report = text(gathered.resolve("report.txt"))
        assertTrue("Crash report: the process ended without saying why" in report, report)
        assertTrue("open requested: README.md" in report, report)
        assertTrue("process: $pid" in report, report)
    }

    @Test
    fun aRunThatEndsWellLeavesNothing() {
        run("clean", crashes = false)
        assertEquals(emptyList(), Crashes.gather(root))
        assertEquals(null, kind(root.resolve("running")))
        assertEquals("logged before the crash\n", text(root.resolve(CrashChild.LOG)))
    }

    /** Runs [CrashChild] as [mode] says, reporting into [root]; its process id. */
    private fun run(mode: String, crashes: Boolean = true): Long {
        val (pid, status) = runChild(mode, root.text)
        if (crashes) assertNotEquals(0, status, "the child ended well") else assertEquals(0, status, "the child failed")
        return pid
    }

    private fun text(file: FilePath): String = runBlocking { systemFiles.read(file).decodeToString() }

    private fun kind(path: FilePath): FileKind? = runBlocking { systemFiles.kind(path) }

    private suspend fun deleteAll(path: FilePath) {
        if (systemFiles.kind(path) == FileKind.DIRECTORY) for (entry in systemFiles.entries(path)) deleteAll(entry.path)
        systemFiles.delete(path)
    }
}

/**
 * The program [NativeCrashesTest] runs: this test program again, with this test alone, told by `TOOLKIT_CRASH_CHILD` how
 * to end. In any other run it does nothing.
 */
class CrashChild {
    @Test
    fun endAsTold() {
        val mode = environment(CHILD) ?: return
        val root = FilePath.of(environment(DIRECTORY)!!)
        check(Crashes.install("crash-test", root)) { "the native handler did not install" }
        // The program's log, open for appending all along, as a program's is.
        val log = systemFiles.appending(root.resolve(LOG))
        log.append("logged before the crash\n")
        Crashes.tell(root.resolve(LOG))
        Crashes.context.trail("opening a file", 4).add("open requested: README.md")
        when (mode) {
            "null-write" -> Crashes.crashOnPurpose(CrashKind.NullWriteOnNativeThread)
            "null-call" -> Crashes.crashOnPurpose(CrashKind.NullCall)
            "exception" -> processUnhandled(IllegalStateException("on purpose"))
            "exit" -> exitNow(3)
            "clean" -> Crashes.ended()
        }
    }

    companion object {
        const val CHILD = "TOOLKIT_CRASH_CHILD"
        const val DIRECTORY = "TOOLKIT_CRASH_TEST_DIRECTORY"
        const val LOG = "program.log"
    }
}

/** What the runtime does with an exception no code caught: its hook, then the process's end. */
@OptIn(kotlin.experimental.ExperimentalNativeApi::class)
private fun processUnhandled(failure: Throwable): Nothing {
    processUnhandledException(failure)
    terminateWithUnhandledException(failure)
}

/** Runs this test program as [CrashChild] in [mode], reporting into [directory]; its process id and exit status. */
internal expect fun runChild(mode: String, directory: String): Pair<Long, Int>

/** Ends this process at once, with no shutdown run, as a process killed outright ends. */
@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
internal fun exitNow(status: Int): Nothing {
    platform.posix._exit(status)
    error("the process went on")
}
