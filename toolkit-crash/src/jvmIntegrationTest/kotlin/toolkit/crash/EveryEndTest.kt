package toolkit.crash

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import kotlin.system.exitProcess
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** However a run ends but well, the next launch finds a report of it saying how: each end made by a process of its own. */
class EveryEndTest {
    private val root: Path = createTempDirectory("crash-every-end")
    private val crashes = root.resolve("crashes")
    private val windows = System.getProperty("os.name").lowercase().startsWith("windows")

    @AfterTest
    fun cleanUp() {
        root.toFile().deleteRecursively()
    }

    /** Runs a process that ends as [how] names, [stop]ped once it says it is ready where given; returns what the next launch gathers. */
    private fun gathered(how: String, stop: ((Process) -> Unit)? = null): List<CrashReport> {
        val java = Path.of(System.getProperty("java.home"), "bin", if (windows) "java.exe" else "java").toString()
        val process = ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), EndingRun::class.java.name, crashes.toString(), how)
            .redirectError(root.resolve("run.log").toFile()).start()
        assertEquals("ready", process.inputStream.bufferedReader().readLine(), Files.readString(root.resolve("run.log")))
        stop?.invoke(process)
        check(process.waitFor(1, TimeUnit.MINUTES)) { "the run did not end" }
        // Windows lets go of an ended process's locks when it gets to it, and a run is gathered once its lock is free.
        val reports = CrashGathering.gather(crashes).toMutableList()
        val until = System.nanoTime() + 10_000_000_000L
        while (runs() > 0 && System.nanoTime() < until) {
            Thread.sleep(50)
            reports += CrashGathering.gather(crashes)
        }
        assertEquals(0, runs(), "every run that ended is gathered")
        return reports
    }

    private fun runs(): Int = crashes.resolve(CrashGathering.RUNNING).let { running ->
        if (Files.isDirectory(running)) Files.list(running).use { it.count().toInt() } else 0
    }

    @Test
    fun aFailureReportedAndThenEndedInOrderKeepsItsReport() {
        val report = gathered("failure").single()
        assertTrue("an exception ended the program" in report.text(), report.text())
        assertEquals("java.lang.IllegalStateException: the window failed", report.summary)
        assertFalse(report.seen, "the next launch shows it")
    }

    @Test
    fun aCallToExitBeforeTheEndIsReportedWithItsCaller() {
        val report = gathered("exit").single()
        assertTrue("the program ended itself without closing" in report.text(), report.text())
        assertTrue("EndingRun.leave" in report.summary, report.summary)
        assertFalse(report.seen)
    }

    @Test
    fun aCallToExitIsAGoodEndOfAProgramThatDoesNotSayItEndsItself() {
        assertEquals(emptyList(), gathered("ordinary exit"))
    }

    @Test
    fun beingAskedToEndIsKeptAsARecordAlreadySeen() {
        // Windows has no such request for a process without a console: ending it there is the kill below.
        if (windows) return
        val report = gathered("wait") { it.destroy() }.single()
        assertTrue("asked it to end (SIGTERM)" in report.summary, report.text())
        assertTrue(report.seen, "nobody is told of what was asked for")
    }

    @Test
    fun aKillIsReported() {
        assertTrue("killed" in gathered("wait") { it.destroyForcibly() }.single().summary)
    }

    @Test
    fun aMainThatReturnsLeavesNothing() {
        assertEquals(emptyList(), gathered("ordinary return"))
    }

    @Test
    fun aMainThatEndsBeforeItsProgramHasClosedIsReported() {
        val report = gathered("return").single()
        assertTrue("main returned or failed" in report.summary, report.text())
        assertFalse(report.seen)
    }

    @Test
    fun ofTwoCallsToExitTheOneThatEndsItIsNamed() {
        val report = gathered("two exits").single()
        assertTrue("EndingRun.leave" in report.summary, report.text())
    }
}

/** A run that installs crash reporting into the directory it is given, says it is ready, and ends as it is told. */
object EndingRun {
    @JvmStatic
    fun main(args: Array<String>) {
        Crashes.install("ending", Path.of(args[0]))
        Crashes.endsItself = !args[1].startsWith("ordinary")
        println("ready")
        when (args[1]) {
            "failure" -> {
                Crashes.exception(IllegalStateException("the window failed"), ends = true)
                Crashes.ended()
                exitProcess(1)
            }
            "exit", "ordinary exit" -> leave()
            "two exits" -> {
                // Holds the shutdown the first call began, until the second one waits on it.
                Runtime.getRuntime().addShutdownHook(Thread { Thread.sleep(1_000) })
                Thread({ Thread.sleep(300); exitProcess(3) }, "a second exit").start()
                leave()
            }
            "wait" -> Thread.sleep(60_000)
        }
    }

    private fun leave(): Unit = exitProcess(0)
}
