package toolkit.crash

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.io.path.createTempDirectory
import kotlin.system.exitProcess
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Crashes a process of its own on purpose, each way native code crashes, and checks the report it leaves: what
 * happened, where (the crashing thread's native frames), every Java thread's stack and the breadcrumbs.
 */
class CrashHandlerTest {
    private val root: Path = createTempDirectory("crash-handler")
    private val windows = System.getProperty("os.name").lowercase().startsWith("windows")

    @AfterTest
    fun cleanUp() {
        root.toFile().deleteRecursively()
    }

    private fun crash(kind: String): CrashReport {
        val java = Path.of(System.getProperty("java.home"), "bin", if (windows) "java.exe" else "java").toString()
        val process = ProcessBuilder(
            java, "-XX:ErrorFile=${root.resolve("hs_err_pid%p.log")}", "-cp", System.getProperty("java.class.path"),
            "toolkit.crash.CrashCliKt", "crash", kind, "--directory", root.resolve("reports").toString(),
        ).redirectErrorStream(true).redirectOutput(root.resolve("$kind.log").toFile()).start()
        check(process.waitFor(2, TimeUnit.MINUTES)) { "the crashing process did not end" }
        assertNotEquals(0, process.exitValue(), "it crashed")
        val reports = CrashGathering.gather(root.resolve("reports"))
        assertEquals(1, reports.size, "one report: ${Files.readString(root.resolve("$kind.log"))}")
        return reports.single()
    }

    private fun assertAboutTheCrash(report: CrashReport, kind: String) {
        val text = report.text()
        assertTrue("crashing on purpose: $kind" in text, "with its breadcrumbs:\n$text")
    }

    @Test
    fun aCallThroughANullFunctionPointerNamesItsCaller() {
        val report = crash("null-call")
        val text = report.text()
        assertTrue("A call into memory that holds no code" in text, text)
        assertTrue(Regex("made from \\S*toolkit-crash\\S*\\+0x[0-9a-f]+ \\(\\S*crashOnPurpose").containsMatchIn(text), text)
        assertTrue("a module already unloaded" !in text, "no frame takes an unloaded module's name falsely:\n$text")
        val java = Files.readString(report.dir.resolve(CrashReport.JAVA_THREADS))
        assertTrue("toolkit.crash.CrashCliKt.main" in java, "with the Java stack that called it:\n$java")
        assertAboutTheCrash(report, "NullCall")
    }

    @Test
    fun aCallThroughANullFunctionPointerOnANativeThread() {
        val report = crash("null-call-native-thread")
        assertTrue("A call into memory that holds no code" in report.text(), report.text())
        assertAboutTheCrash(report, "NullCallOnNativeThread")
    }

    @Test
    fun aWriteToAddressZeroOnANativeThread() {
        val report = crash("null-write-native-thread")
        if (windows) {
            assertTrue("writing address 0x0000000000000000" in report.text(), report.text())
            assertDumped(report)
        } else {
            // On Linux the JVM sees the fault first and reports it, then aborts, which the handler reports.
            assertTrue(Files.exists(report.dir.resolve(CrashReport.HS_ERR)), "with the JVM's own report")
        }
        assertAboutTheCrash(report, "NullWriteOnNativeThread")
    }

    @Test
    fun abortIsReportedWhereItWasCalled() {
        val report = crash("abort")
        assertTrue("abort" in report.summary, report.summary)
        assertTrue("crashOnPurpose" in report.text() || "toolkit-crash" in report.text(), report.text())
        assertAboutTheCrash(report, "Abort")
    }

    /** On Windows, that another process wrote [report]'s minidump: of its threads and modules, and of the access violation it ended by. */
    private fun assertDumped(report: CrashReport) {
        val file = report.dir.resolve(CrashReport.MINIDUMP)
        assertTrue(Files.exists(file), report.text())
        val dump = ByteBuffer.wrap(Files.readAllBytes(file)).order(ByteOrder.LITTLE_ENDIAN)
        println("minidump: ${dump.capacity() / 1024} KB")
        assertEquals(0x504d444d, dump.getInt(0), "MDMP")
        val streams = (0 until dump.getInt(8)).associate { i -> (dump.getInt(12) + i * 12).let { at -> dump.getInt(at) to dump.getInt(at + 8) } }
        // MINIDUMP_STREAM_TYPE: the threads, the modules and the exception.
        assertTrue(streams.keys.containsAll(listOf(3, 4, 6)), "streams ${streams.keys}")
        assertTrue(dump.getInt(streams.getValue(3)) > 5, "the JVM's threads")
        assertEquals(0xC0000005.toInt(), dump.getInt(streams.getValue(6) + 8), "the exception")
        assertTrue("minidump.dmp beside this report" in report.text(), report.text())
    }

    /** A crash while other threads are inside the process's heap: its report and minidump are whole, and the process ends. */
    @Test
    fun aBusyProcessThatCrashesEnds() {
        val process = busy("crash")
        assertNotEquals(0, process.exitValue(), "it crashed")
        val report = CrashGathering.gather(root.resolve("reports")).single()
        if (windows) assertDumped(report)
    }

    /** A report taken while other threads are inside the process's heap, whose lock no thread of the report may wait for in vain. */
    @Test
    fun reportsOfABusyProcessAllEnd() {
        val process = busy("report")
        assertEquals(0, process.exitValue(), Files.readString(root.resolve("busy.log")))
    }

    /** [BusyRun] as [mode] says, ended; a failure where it stood still. */
    private fun busy(mode: String): Process {
        val java = Path.of(System.getProperty("java.home"), "bin", if (windows) "java.exe" else "java").toString()
        val log = root.resolve("busy.log")
        val process = ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), BusyRun::class.java.name, root.resolve("reports").toString(), mode)
            .redirectErrorStream(true).redirectOutput(log.toFile()).start()
        val ended = process.waitFor(3, TimeUnit.MINUTES)
        if (!ended) process.destroyForcibly().waitFor()
        assertTrue(ended, "it stood still, having said:\n${Files.readString(log)}")
        return process
    }
}

/** Reports itself again and again into the directory it is given, or crashes, while its other threads take and free memory without a pause. */
internal object BusyRun {
    private const val REPORTS = 20

    @JvmStatic
    fun main(args: Array<String>) {
        check(Crashes.install("busy", Path.of(args[0]))) { "the native crash handler is not available here" }
        val memory = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null) as sun.misc.Unsafe
        repeat(maxOf(4, Runtime.getRuntime().availableProcessors() * 2)) { number ->
            thread(isDaemon = true, name = "busy $number") {
                val held = LongArray(64)
                var next = 0
                while (true) {
                    if (held[next] != 0L) memory.freeMemory(held[next])
                    // Past 16 KB, where Windows' heap no longer serves from lists that take no lock.
                    held[next] = memory.allocateMemory(20_000L + (next * 9973 + number * 3301) % 200_000)
                    next = (next + 1) % held.size
                }
            }
        }
        if (args[1] == "crash") {
            Thread.sleep(500)
            Crashes.crashOnPurpose(CrashKind.NullWriteOnNativeThread)
        }
        repeat(REPORTS) { number ->
            val report = checkNotNull(Crashes.report("busy $number")) { "report $number was not kept" }
            check(Files.size(report.resolve(CrashReport.REPORT)) > 0) { "report $number is empty" }
            println("report $number")
        }
        exitProcess(0)
    }
}
