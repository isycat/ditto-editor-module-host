package toolkit.shell

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A program's processes end with it ([OwnProcesses]): a program (a Java of its own, [OwnedTree]) contains its processes,
 * starts one that leaves its starter's tree as a build daemon does, and ends; nothing it started runs on. Killed, as a
 * crash ends it, the system (Windows' job) or toolkit-keeper (Linux, macOS) ends them all the same, while what it started
 * apart (the person's) runs on.
 */
class OwnProcessesTest {
    private val windows = System.getProperty("os.name").startsWith("Windows")
    private val java = Path.of(System.getProperty("java.home"), "bin", if (windows) "java.exe" else "java").toString()

    // The program's home, as a product's (its keeper's cache is there): its own, removed after each test.
    private val home = Files.createTempDirectory("own-processes-test")

    @kotlin.test.AfterTest
    fun removeHome() {
        home.toFile().deleteRecursively()
    }

    /**
     * Runs [OwnedTree] with [mode] (its arguments), as a product's program runs (named, with a home of its own): it prints what it started,
     * a line each (`own <pid>`, `apart <pid>`), then `ready`.
     */
    private fun run(vararg mode: String): Pair<Process, Map<String, List<Long>>> {
        val product = "own-processes-test"
        val process = ProcessBuilder(
            java, "-D${toolkit.files.Product.PROPERTY}=$product", "-D$product.preferences.home=$home",
            "-cp", System.getProperty("java.class.path"), OwnedTree::class.java.name, *mode,
        )
            .redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val said = HashMap<String, MutableList<Long>>()
        val lines = process.inputStream.bufferedReader()
        while (true) {
            val line = lines.readLine() ?: error("the program ended before it was ready")
            if (line == "ready") break
            val (kind, pid) = line.split(' ')
            said.getOrPut(kind) { ArrayList() } += pid.toLong()
        }
        return process to said
    }

    private fun alive(pid: Long) = ProcessHandle.of(pid).map { it.isAlive }.orElse(false)

    /** Whether every one of [pids] has ended, waiting up to 10 s for the system to end them. */
    private fun ended(pids: List<Long>): Boolean {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (System.nanoTime() < until) {
            if (pids.none(::alive)) return true
            Thread.onSpinWait()
        }
        return pids.none(::alive)
    }

    @Test
    fun whatAProgramStartedEndsAsItQuits() {
        val (process, said) = run("quit")
        val own = said["own"].orEmpty()
        assertTrue(own.isNotEmpty(), "it started processes")
        assertEquals(0, process.waitFor())
        try {
            assertTrue(ended(own), "what it started ended with it: ${own.filter(::alive)} still run")
        } finally {
            own.forEach { pid -> ProcessHandle.of(pid).ifPresent { it.destroyForcibly() } }
        }
    }

    @Test
    fun whatAProgramStartedEndsAsItIsKilledButWhatIsThePersonsRunsOn() {
        val (process, said) = run("kill")
        val own = said["own"].orEmpty()
        val apart = said["apart"].orEmpty()
        try {
            assertTrue(own.isNotEmpty() && apart.isNotEmpty(), "it started its own processes and one apart: $said")
            process.destroyForcibly().waitFor()
            assertTrue(ended(own), "what it started ended with it: ${own.filter(::alive)} still run")
            assertTrue(apart.all(::alive), "what it started apart runs on")
        } finally {
            (own + apart).forEach { pid -> ProcessHandle.of(pid).ifPresent { it.destroyForcibly() } }
        }
    }

    /** As a program does that starts its new version and ends: asked for while the keeper is busy, and the program gone by when it hears again. */
    @Test
    fun whatAProgramAsksForRightBeforeItEndsStarts() {
        if (windows) return
        val asked = home.resolve("asked")
        val (process, _) = run("ask", asked.toString())
        process.waitFor()
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!Files.exists(asked) && System.nanoTime() < until) Thread.sleep(10)
        assertTrue(Files.exists(asked), "the keeper started what was asked for last")
    }
}

/**
 * A program for [OwnProcessesTest]: contains its processes, starts a long one that leaves its starter's tree (on Windows
 * through `cmd /c start`, as Gradle starts its daemon; elsewhere a shell's `&`), says what it started, then quits
 * (`quit`) or waits to be killed (`kill`), having started one for the person (on Windows apart from its job; elsewhere by
 * the keeper). With `ask` it only asks the keeper for something and ends ([askLast]).
 */
object OwnedTree {
    @JvmStatic
    fun main(args: Array<String>) {
        OwnProcesses.contain()
        if (args.firstOrNull() == "ask") askLast(Path.of(args[1]))
        val windows = System.getProperty("os.name").startsWith("Windows")
        val long = if (windows) listOf("cmd.exe", "/d", "/c", "start", "/b", "ping", "-n", "300", "127.0.0.1") else listOf("/bin/sh", "-c", "sleep 300 & sleep 300")
        val starter = ProcessBuilder(long).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        // Until what it starts is running.
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (System.nanoTime() < until && starter.descendants().count() == 0L) Thread.onSpinWait()
        val own = listOf(starter.toHandle()) + starter.descendants().toList()
        for (process in own) println("own ${process.pid()}")
        if (args.firstOrNull() == "kill") {
            val apart = if (windows) {
                WindowsJob.startApart(windowsCommandLine(listOf("ping", "-n", "300", "127.0.0.1")), null, System.getenv())
            } else {
                // Started by the keeper in a session of its own: found by its own seconds, which no other process has.
                val seconds = "300.${ProcessHandle.current().pid()}"
                check(OwnProcesses.startForPerson(listOf("sleep", seconds), null, System.getenv())) { "the keeper did not take it: ${OwnProcesses.keeperState()}" }
                val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
                var found: Long? = null
                while (found == null && System.nanoTime() < until) {
                    found = ProcessHandle.allProcesses().filter { process ->
                        process.info().arguments().map { seconds in it }.orElse(false)
                    }.findFirst().map(ProcessHandle::pid).orElse(null)
                }
                found ?: error("what the keeper started for the person is not running")
            }
            println("apart $apart")
        }
        println("ready")
        System.out.flush()
        if (args.firstOrNull() == "kill") Thread.sleep(Long.MAX_VALUE)
    }

    /** Asks the keeper for [asked] to be made as it is busy with much else, and ends at once: never returns. */
    private fun askLast(asked: Path) {
        fun ask(vararg command: String) = check(OwnProcesses.startForPerson(command.toList(), null, emptyMap())) { "the keeper did not take it: ${OwnProcesses.keeperState()}" }
        println("ready")
        System.out.flush()
        val busy = asked.resolveSibling("busy")
        // By when the file in the middle is there, the keeper has read all of these, and still has the later ones to start, which
        // takes longer than a Java takes to end.
        repeat(300) { ask("true") }
        ask("touch", busy.toString())
        repeat(1500) { ask("true") }
        while (!Files.exists(busy)) Thread.onSpinWait()
        ask("touch", asked.toString())
        Runtime.getRuntime().halt(0)
    }
}
