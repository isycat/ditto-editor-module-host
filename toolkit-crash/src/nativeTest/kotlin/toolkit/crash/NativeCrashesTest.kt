package toolkit.crash

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.cstr
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toCPointer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.systemFiles
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker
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

    @OptIn(kotlin.experimental.ExperimentalNativeApi::class)
    @Test
    fun aCrashInNativeCodeIsReportedWithTheBreadcrumbs() {
        val pid = run("null-write")
        val report = text(root.resolve("running/$pid/report.txt"))
        assertTrue("Crash report: the process crashed" in report, report)
        assertTrue("What happened: " in report, report)
        assertTrue("open requested: README.md" in report, report)
        // The program's own functions by their names, static ones too.
        assertTrue("(crashingThread+0x" in report, report)
        if (Platform.osFamily == OsFamily.WINDOWS) {
            assertTrue("minidump.dmp beside this report" in report, report)
            val dump = runBlocking { systemFiles.read(root.resolve("running/$pid/minidump.dmp")) }
            assertEquals("MDMP", dump.decodeToString(0, 4))
        }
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
    fun aCoroutineThatFailsEndsNothingAndIsKeptAsARecord() {
        run("coroutine", crashes = false)
        assertEquals(emptyList(), Crashes.gather(root), "the run itself ended well")
        val kept = runBlocking { systemFiles.entries(root) }.single { it.kind == FileKind.DIRECTORY && it.path.name != "running" }
        val report = text(kept.path.resolve("report.txt"))
        assertTrue("Crash report: an exception no one caught" in report, report)
        assertTrue("IllegalStateException: in a coroutine" in report, report)
        assertEquals(FileKind.FILE, kind(kept.path.resolve(".seen")), "a record, not shown")
    }

    @Test
    fun aLibraryThatEndsTheProcessSaysWhy() {
        val pid = run("abort-saying")
        val report = text(root.resolve("running/$pid/report.txt"))
        assertTrue("What ended it said: panic in a function that cannot unwind" in report, report)
        assertTrue("having said: panic in a function that cannot unwind; its report is in" in text(root.resolve(CrashChild.LOG)))
    }

    /** On Windows on a worker, whose stack keeps room for the handler as the main thread's does; elsewhere on the main thread. */
    @Test
    fun aStackOverflowIsReported() {
        val pid = run("overflow")
        val report = text(root.resolve("running/$pid/report.txt"))
        assertTrue("Crash report: the process crashed" in report, report)
        assertTrue("overflows" in report, report)
    }

    @Test
    fun aKilledRunsLastSignOfLifeIsItsLastBreadcrumb() {
        val pid = run("late")
        val run = root.resolve("running/$pid")
        val last = checkNotNull(CrashContext.lastWritten(runBlocking { systemFiles.read(run.resolve("context.bin")) }))
        val started = runBlocking { systemFiles.modified(run.resolve("session.txt")) }!!
        assertTrue(last - started >= 1500, "${last - started} ms after its start")
        val report = text(Crashes.gather(root).single().resolve("report.txt"))
        assertTrue("time: ${localTime(last).second} (its last sign of life)" in report, report)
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
    fun aReportIsKeptWithoutEndingTheRun() {
        val pid = run("report", crashes = false)
        assertEquals(emptyList(), Crashes.gather(root), "the run itself ended well")
        val kept = runBlocking { systemFiles.entries(root) }.single { it.kind == FileKind.DIRECTORY && it.path.name != "running" }
        assertTrue(kept.path.name.endsWith("-$pid-report"), kept.path.name)
        val report = text(kept.path.resolve("report.txt"))
        assertTrue("the graphics device was lost" in report, report)
        assertTrue("open requested: README.md" in report, report)
        assertEquals(null, kind(kept.path.resolve(".seen")), "the next launch shows it")
    }

    /** On Windows, whose reports have every thread's stack: a thread that runs on as it is reported has its stack of one moment, down to its start. */
    @OptIn(kotlin.experimental.ExperimentalNativeApi::class)
    @Test
    fun aRunningThreadsStackIsWholeInAReport() {
        if (Platform.osFamily != OsFamily.WINDOWS) return
        run("busy", crashes = false)
        val kept = runBlocking { systemFiles.entries(root) }.filter { it.kind == FileKind.DIRECTORY && it.path.name != "running" }
        assertEquals(CrashChild.BUSY_REPORTS, kept.size)
        val stacks = kept.flatMap { text(it.path.resolve("threads.txt")).split("\n  thread ").drop(1) }
        val broken = stacks.filter { "RtlUserThreadStart" !in it }
        assertTrue(stacks.size >= CrashChild.BUSY_REPORTS * CrashChild.BUSY_THREADS, "${stacks.size} stacks")
        assertTrue(broken.isEmpty(), "${broken.size} of ${stacks.size} stacks don't reach their thread's start:\n${broken.take(3).joinToString("\n")}")
    }

    @Test
    fun itsLaunchersRecordSaysHowAKilledRunEnded() {
        // The program's own process is not known before it runs: the launcher writes its record after.
        val record = root.resolve("launches/400.txt")
        val pid = run("exit")
        runBlocking {
            systemFiles.makeDirectories(record.parent!!)
            systemFiles.write(record, "launcher record\r\n\r\napp: crash-test\r\nprocess: 400\r\napp process: $pid\r\nended by signal 9 (Killed)\r\n".encodeToByteArray())
            systemFiles.write(record.parent!!.resolve("400.stderr.txt"), "out of memory\n".encodeToByteArray())
            val session = root.resolve("running/$pid/session.txt")
            systemFiles.write(session, (text(session) + "record=${record.text}\n").encodeToByteArray())
        }
        val gathered = Crashes.gather(root).single()
        val report = text(gathered.resolve("report.txt"))
        assertTrue("What happened: the process ended without running its shutdown: ended by signal 9 (Killed)" in report, report)
        assertTrue("  out of memory" in report, report)
        assertTrue("its last sign of life" !in report, report)
        assertEquals(null, kind(record), "gathered with the report")
        assertEquals(FileKind.FILE, kind(gathered.resolve("launcher.txt")))
    }

    @Test
    fun anotherLaunchsRecordIsLeftToIt() {
        val record = root.resolve("500.txt")
        val pid = run("exit")
        runBlocking {
            systemFiles.write(record, "launcher record\n\napp: crash-test\nprocess: 500\napp process: ${pid + 1}\nexit code 1\n".encodeToByteArray())
            val session = root.resolve("running/$pid/session.txt")
            systemFiles.write(session, (text(session) + "record=${record.text}\n").encodeToByteArray())
        }
        val report = text(Crashes.gather(root).single().resolve("report.txt"))
        assertTrue("exit code" !in report, report)
        assertEquals(FileKind.FILE, kind(record))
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
}

/** Deletes [path] with all in it. */
internal suspend fun deleteAll(path: FilePath) {
    if (systemFiles.kind(path) == FileKind.DIRECTORY) for (entry in systemFiles.entries(path)) deleteAll(entry.path)
    systemFiles.delete(path)
}

/**
 * The program [NativeCrashesTest] runs: this test program again, with this test alone, told by `TOOLKIT_CRASH_CHILD` how
 * to end. In any other run it does nothing.
 */
@OptIn(kotlin.native.concurrent.ObsoleteWorkersApi::class, kotlin.experimental.ExperimentalNativeApi::class, kotlinx.cinterop.ExperimentalForeignApi::class)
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
            "late" -> {
                platform.posix.usleep(2_000_000u)
                Crashes.context.value("late").set("two seconds on")
                exitNow(3)
            }
            "coroutine" -> {
                runBlocking { CoroutineScope(Dispatchers.Default).launch { error("in a coroutine") }.join() }
                Crashes.ended()
                exitNow(0)
            }
            "abort-saying" -> memScoped {
                Crashes.aborts.toCPointer<CFunction<(CPointer<ByteVar>) -> Unit>>()!!("panic in a function that cannot unwind".cstr.ptr)
            }
            "overflow" -> {
                if (Platform.osFamily == OsFamily.WINDOWS) Worker.start().execute(TransferMode.SAFE, {}) { println(overflows(1)) }.result
                else println(overflows(1))
            }
            "report" -> {
                checkNotNull(Crashes.report("the graphics device was lost")) { "no report was kept" }
                Crashes.ended()
            }
            "busy" -> {
                repeat(BUSY_THREADS) { number ->
                    Worker.start().executeAfter(0) {
                        var seed = number.toLong()
                        while (true) seed = callAndReturn(seed, 20)
                    }
                }
                repeat(BUSY_REPORTS) { checkNotNull(Crashes.report("busy")) { "no report was kept" } }
                Crashes.ended()
                exitNow(0)
            }
            "clean" -> Crashes.ended()
        }
    }

    companion object {
        const val CHILD = "TOOLKIT_CRASH_CHILD"
        const val DIRECTORY = "TOOLKIT_CRASH_TEST_DIRECTORY"
        const val LOG = "program.log"
        const val BUSY_THREADS = 4
        const val BUSY_REPORTS = 10
    }
}

/**
 * Calls three functions in an order [seed] makes, each with a frame of another size, and returns: a stack read a moment later
 * has its return addresses elsewhere, so a walk over two moments finds none where it looks.
 */
private fun callAndReturn(seed: Long, depth: Int): Long {
    if (depth == 0) return seed
    val next = seed * 6364136223846793005 + 1442695040888963407
    return when (((next ushr 33) % 3).toInt()) {
        0 -> smallFrame(next, depth - 1)
        1 -> middleFrame(next, depth - 1)
        else -> largeFrame(next, depth - 1)
    }
}

/** Calls itself until its thread has no stack left. */
private fun overflows(depth: Int): Long = if (depth == Int.MAX_VALUE) 0 else overflows(depth + 1) * 31 + depth

private fun smallFrame(seed: Long, depth: Int): Long = callAndReturn(seed, depth) + 1

private fun middleFrame(seed: Long, depth: Int): Long {
    val a = seed xor 1
    val b = seed xor 2
    val c = seed xor 3
    val d = seed xor 4
    val e = seed xor 5
    return callAndReturn(seed, depth) + a + b * c + d * e
}

private fun largeFrame(seed: Long, depth: Int): Long {
    val a = seed xor 1
    val b = seed xor 2
    val c = seed xor 3
    val d = seed xor 4
    val e = seed xor 5
    val f = seed xor 6
    val g = seed xor 7
    val h = seed xor 8
    val i = seed xor 9
    val j = seed xor 10
    val k = seed xor 11
    return callAndReturn(seed, depth) + a + b * c + d * e + f * g + h * i + j * k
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
