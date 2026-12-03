package toolkit.crash

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Crashes a process of its own on purpose, each way native code crashes, and checks the report it leaves: what
 * happened, where (the crashing thread's native frames), every Java thread's stack, the breadcrumbs and, on Windows, a
 * minidump.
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
            "toolkit.crash.CrashCliKt", "crash", kind, "--folder", root.resolve("reports").toString(),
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
        if (windows) assertTrue(Files.size(report.folder.resolve(CrashReport.MINIDUMP)) > 0, "with a minidump")
    }

    @Test
    fun aCallThroughANullFunctionPointerNamesItsCaller() {
        val report = crash("null-call")
        val text = report.text()
        assertTrue("A call into memory that holds no code" in text, text)
        assertTrue(Regex("made from \\S*toolkit-crash\\S*\\+0x[0-9a-f]+ \\(\\S*crashOnPurpose").containsMatchIn(text), text)
        assertTrue("a module already unloaded" !in text, "no frame takes an unloaded module's name falsely:\n$text")
        val java = Files.readString(report.folder.resolve(CrashReport.JAVA_THREADS))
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
        } else {
            // On Linux the JVM sees the fault first and reports it, then aborts, which the handler reports.
            assertTrue(Files.exists(report.folder.resolve(CrashReport.HS_ERR)), "with the JVM's own report")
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
}
