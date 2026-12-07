package toolkit.crash

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A run that ends well leaves nothing behind: a process of its own installs crash reporting, the native handler with
 * it where it loads, keeps breadcrumbs, and ends cleanly ([Crashes.ended]); its directory holds no file afterwards.
 */
class CleanEndTest {
    private val root: Path = createTempDirectory("crash-clean-end")
    private val windows = System.getProperty("os.name").lowercase().startsWith("windows")

    @AfterTest
    fun cleanUp() {
        root.toFile().deleteRecursively()
    }

    @Test
    fun aRunThatEndsWellLeavesNoFileBehind() {
        val java = Path.of(System.getProperty("java.home"), "bin", if (windows) "java.exe" else "java").toString()
        val directory = root.resolve("player").resolve("crashes")
        val log = root.resolve("run.log")
        val process = ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), CleanRun::class.java.name, directory.toString())
            .redirectErrorStream(true).redirectOutput(log.toFile()).start()
        check(process.waitFor(2, TimeUnit.MINUTES)) { "the run did not end" }
        assertEquals(0, process.exitValue(), Files.readString(log))
        assertEquals("native ${NativeCrashHandler.loaded}", Files.readString(log).lines().first { it.startsWith("native ") })
        val left = Files.walk(root.resolve("player")).use { paths -> paths.filter(Files::isRegularFile).toList() }
        assertEquals(emptyList(), left, "the run left nothing in its directory")
    }
}

/** A run that installs crash reporting into the directory it is given, keeps a breadcrumb and ends well. */
object CleanRun {
    @JvmStatic
    fun main(args: Array<String>) {
        val native = Crashes.install("clean", Path.of(args[0]))
        println("native $native")
        Crashes.context.value("doing").set("ending well")
        Crashes.ended()
        // A breadcrumb written after the end lands in memory, not in a file mapped and gone.
        Crashes.context.value("after").set("still writable")
        println(Crashes.context.snapshot())
    }
}
