package toolkit.packaging

import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.TimeUnit
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * A single-file app kept in the person's home (single.c, "An app kept in the person's home"): every copy of it shares the
 * apps directory there, and what it removes there, and beside itself where an earlier one unpacked, is only what a launcher
 * made, never through a link and never what a run uses. Run on Linux and Windows, each with its own launcher, in a home of
 * the test's own.
 */
@OptIn(kotlin.io.path.ExperimentalPathApi::class)
class SingleFileHomeTest {
    private val scratch: Path = Files.createTempDirectory("toolkit-single-home")
    private val windows = PackageSystem.host() == PackageSystem.WINDOWS
    private val runsHere = windows || PackageSystem.host() == PackageSystem.LINUX
    private val home = scratch.resolve("home").createDirectories()
    private val apps = home.resolve(".acme/apps")
    private val waiting = mutableListOf<Process>()

    @AfterTest
    fun cleanUp() {
        waiting.forEach { it.destroyForcibly().waitFor() }
        // The app ends with its launcher, a moment after it.
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (runCatching { scratch.deleteRecursively() }.isFailure && System.nanoTime() < deadline) Thread.sleep(100)
    }

    @Test
    fun everyCopySharesTheHomesDirectoryAndAStartRemovesTheOtherVersions() {
        if (!runsHere) return
        val first = program("first", "one")
        val second = program("second", "two")
        run(first)
        assertEquals(listOf(version(first)), names(apps))
        assertEquals(listOf(first.name), names(first.parent), "nothing beside the program")
        // The same version from another place unpacks nothing again.
        val copy = scratch.resolve("copy").createDirectories().resolve(first.name)
        Files.copy(first, copy, java.nio.file.StandardCopyOption.COPY_ATTRIBUTES)
        val mark = Files.getLastModifiedTime(apps.resolve(version(first)).resolve(".unpacked"))
        run(copy)
        assertEquals(mark, Files.getLastModifiedTime(apps.resolve(version(first)).resolve(".unpacked")))
        run(second)
        assertEquals(listOf(version(second)), names(apps))
        assertEquals(listOf(second.name), names(second.parent))
    }

    @Test
    fun aVersionARunUsesStaysAndGoesOnceItEnded() {
        if (!runsHere) return
        val old = program("old", "one")
        val new = program("new", "two")
        val running = start(old)
        // As an update is: the new program started while the old one runs, and again.
        run(new)
        run(new)
        assertTrue(running.isAlive)
        assertTrue(apps.resolve(version(old)).resolve(".unpacked").exists(), "the version a run uses")
        assertTrue(apps.resolve("temp/probe").isDirectory(), "its temporary directory")
        assertTrue(apps.resolve("probe.lock").exists())
        assertTrue(names(apps.resolve("launches/probe")).isNotEmpty(), "its record")
        end(running)
        assertEquals(listOf(version(new), version(old)).sorted(), names(apps), "the last run to end leaves the versions alone")
        run(new)
        assertEquals(listOf(version(new)), names(apps))
    }

    @Test
    fun aRunWhoseLauncherIsKilledIsTidiedByTheNext() {
        if (!runsHere) return
        val program = program("out", "one")
        val running = start(program)
        running.destroyForcibly().waitFor()
        assertTrue("${version(program)}.running" in names(apps))
        run(program)
        // The killed run's record stays, as a bad end's does.
        assertEquals(listOf("launches", version(program)), names(apps))
        assertEquals(1, names(apps.resolve("launches/probe")).size)
    }

    @Test
    fun onlyTheLastFewBadEndsKeepWhatTheyLeft() {
        if (!runsHere) return
        val program = program("out", "one")
        val records = apps.resolve("launches/probe").createDirectories()
        fun left(name: String, minutesAgo: Long, text: String = "") =
            records.resolve(name).also { it.writeText(text); Files.setLastModifiedTime(it, FileTime.fromMillis(System.currentTimeMillis() - minutesAgo * 60_000)) }
        fun record(app: Long) = if (windows) "launcher record\r\n\r\napp: probe\r\napp process: $app\r\n" else "app probe\nlauncher pid 1\napp process: $app\n"
        // Ends of processes no system gives: seven with a record, the JVM's report of one written after it, and a heap dump whose record went.
        val base = 4_000_000_000
        for (i in 1..7L) left("${base + i}.txt", 10 * i, record(base + 100 + i))
        left("hs_err_pid${base + 107}.log", 5)
        left("${base + 6}.stderr.txt", 60)
        left("java_pid${base + 200}.hprof", 600)
        // None of these is a launcher's.
        val others = listOf("notes.txt", "12.txt", "dumps", "${base + 8}.txt.bak", "java_pid5.hprof.old")
        for (other in others) left(other, 10_000, "the person's")
        run(program, 3)
        val kept = names(records)
        assertEquals(others.sorted(), kept.filter { it in others })
        val ends = kept - others.toSet()
        // This run's, the 7th's by its report, then the 1st to the 3rd.
        val own = ends.filter { !it.contains("${base / 100_000}") }
        assertTrue(own.any { it.endsWith(".txt") }, "$ends")
        assertEquals(
            listOf("${base + 1}.txt", "${base + 2}.txt", "${base + 3}.txt", "${base + 7}.txt", "hs_err_pid${base + 107}.log").sorted(),
            (ends - own.toSet()).sorted(),
        )
    }

    @Test
    fun whatAnEarlierOneLeftBesideTheProgramGoes() {
        if (!runsHere) return
        val out = scratch.resolve("Desktop")
        val before = program("Desktop", "one", home = null, file = "before")
        run(before)
        run(before, 3)
        val beside = out.resolve("apps")
        beside.resolve("probe.opening").writeText("0.5 900")
        beside.resolve("crashes").createDirectories()
        assertTrue(version(before) in names(beside))
        val now = program("Desktop", "two")
        run(now)
        assertEquals(listOf(before.name, now.name).sorted(), names(out))
        assertEquals(listOf(version(now)), names(apps))
    }

    @Test
    fun whatIsNotTheLaunchersStaysBesideTheProgram() {
        if (!runsHere) return
        val before = program("Desktop", "one", home = null, file = "before")
        run(before)
        val beside = scratch.resolve("Desktop/apps")
        val key = "0123456789abcdef0123456789abcdef"
        val outside = scratch.resolve("outside").createDirectories().also { it.resolve("photo").writeText("the person's"); it.resolve(".unpacked").writeText("") }
        link(beside.resolve("probe-$key"), outside)
        // Another app's, a copy the person made, one no launcher marked, the app's cache, and the person's own.
        beside.resolve("probe-more-$key").createDirectories().resolve(".unpacked").writeText("")
        beside.resolve("probe-$key.backup").createDirectories().resolve("photo").writeText("the person's")
        beside.resolve("probe-${key.reversed()}").createDirectories().resolve("photo").writeText("the person's")
        beside.resolve("cache/web").createDirectories().resolve("kept").writeText("the app's")
        beside.resolve("temp/probe").createDirectories().resolve("kept").writeText("the app's")
        beside.resolve("notes.txt").writeText("the person's")
        val records = scratch.resolve("records").createDirectories().also { it.resolve("4000000001.txt").writeText(if (windows) "launcher record" else "app probe") }
        Files.delete(beside.resolve("launches/probe"))
        link(beside.resolve("launches/probe"), records)
        run(program("Desktop", "two"))
        assertEquals(
            listOf("cache", "launches", "notes.txt", "probe-$key", "probe-$key.backup", "probe-${key.reversed()}", "probe-more-$key", "probe.lock", "temp").sorted(),
            names(beside),
        )
        assertEquals(listOf(".unpacked", "photo"), names(outside), "what a link leads to")
        assertEquals(listOf("4000000001.txt"), names(records), "what a link leads to")
        assertTrue(beside.resolve("probe-$key.backup/photo").exists() && beside.resolve("probe-${key.reversed()}/photo").exists())
        assertTrue(beside.resolve("temp/probe/kept").exists() && beside.resolve("cache/web/kept").exists())
    }

    @Test
    fun anAppsDirectoryThatIsALinkIsLeftWhole() {
        if (!runsHere) return
        val before = program("elsewhere", "one", home = null)
        run(before)
        val elsewhere = scratch.resolve("elsewhere/apps")
        val was = names(elsewhere)
        val now = program("Desktop", "two")
        link(now.resolveSibling("apps"), elsewhere)
        run(now)
        assertEquals(was, names(elsewhere))
    }

    @Test
    fun anOlderOneThatRunsBesideTheProgramIsLeftUntilItEnds() {
        if (!runsHere) return
        val before = program("Desktop", "one", home = null, file = "before")
        val now = program("Desktop", "two")
        val running = start(before)
        val beside = scratch.resolve("Desktop/apps")
        val was = names(beside)
        run(now)
        assertTrue(running.isAlive)
        assertEquals(was, names(beside))
        assertTrue(beside.resolve(version(before)).resolve(".unpacked").exists() && beside.resolve("temp/probe").isDirectory())
        end(running)
        run(now)
        assertTrue(!beside.exists(), "${if (beside.exists()) names(beside) else ""}")
    }

    @Test
    fun aProgramInTheHomesOwnDirectoryKeepsItsVersion() {
        if (!runsHere) return
        val program = program("home/.acme", "one")
        run(program)
        run(program)
        assertEquals(listOf(version(program)), names(apps))
    }

    @Test
    fun linksInTheHomesDirectoryAreNeverFollowed() {
        if (!runsHere) return
        val old = program("old", "one")
        run(old)
        val outside = scratch.resolve("outside").createDirectories().also { it.resolve("photo").writeText("the person's") }
        val key = "0123456789abcdef0123456789abcdef"
        // In a version that goes, and named as one, as an unfinished one and as a marker's version.
        link(apps.resolve(version(old)).resolve("link"), outside)
        link(apps.resolve("probe-$key"), outside)
        link(apps.resolve("probe-$key.12.removing"), outside)
        val new = program("new", "two")
        run(new)
        assertEquals(listOf("photo"), names(outside))
        assertTrue(version(old) !in names(apps), "${names(apps)}")
    }

    @Test
    fun aCompanionUsesTheHomesDirectoryAndLeavesNothingElse() {
        if (!runsHere) return
        val directory = app("one")
        val command = if (windows) "probe-cli.exe" else "bin/probe-cli"
        if (windows) Files.copy(Path.of(System.getenv("SystemRoot"), "System32", "cmd.exe"), directory.resolve(command)) else {
            directory.resolve(command).writeText("#!/bin/sh\nexit \$1\n")
            Files.setPosixFilePermissions(directory.resolve(command), PosixFilePermissions.fromString("rwxr-xr-x"))
        }
        val program = scratch.resolve("out").createDirectories().resolve(if (windows) "probe.exe" else "probe")
        SingleFile.write(directory, launcher, program, "acme", home = ".acme")
        val companion = SingleFile.writeCompanion(directory, command, program)
        val run = process(listOf(companion.toString()) + if (windows) listOf("/c", "exit", "4") else listOf("4"))
        val said = run.inputStream.bufferedReader().readText()
        assertTrue(run.waitFor(60, TimeUnit.SECONDS))
        assertEquals(4, run.exitValue(), said)
        assertEquals(listOf(version(program)), names(apps))
        assertEquals(listOf(companion.name, program.name).sorted(), names(program.parent))
    }

    @Test
    fun withNoHomeToWriteInItUnpacksBesideItself() {
        if (!runsHere) return
        val program = program("out", "one")
        run(program, home = scratch.resolve("no such home"))
        assertEquals(listOf(version(program)), names(program.resolveSibling("apps")))
        assertTrue(!scratch.resolve("no such home").exists())
    }

    @Test
    fun aHomeNamedInAnyLettersRunsTheApp() {
        if (!runsHere) return
        val program = program("out", "one")
        for (name in listOf("Zo\u00EB", "\u0141ukasz \u65E5\u672C")) {
            val home = scratch.resolve(name).createDirectories()
            run(program, home = home)
            // Java on Windows is given its paths in the system's code page: one that has not these letters leaves the app beside its program.
            val there = home.resolve(".acme/apps")
            val at = if (windows && !there.exists()) program.resolveSibling("apps") else there
            assertEquals(listOf(version(program)), names(at), name)
        }
    }

    @Test
    fun runsStartedAndEndedAtOnceAllRunAndLeaveOneVersion() {
        if (!runsHere) return
        val programs = listOf(program("first", "one"), program("second", "one"))
        repeat(3) {
            val runs = List(6) { process(listOf(programs[it % 2].toString(), "0")) }
            for (run in runs) {
                val said = run.inputStream.bufferedReader().readText()
                assertTrue(run.waitFor(120, TimeUnit.SECONDS))
                assertEquals(0, run.exitValue(), said)
            }
        }
        run(programs[0])
        assertEquals(listOf(version(programs[0])), names(apps))
    }

    @Test
    fun onlyADirectorysOwnNameIsAHome() {
        for (good in listOf(".acme", "acme", ".acme-works", "Acme2")) assertTrue(SingleFile.isHome(good), good)
        for (bad in listOf("", ".", "..", "a/b", "a\\b", "C:", "AppData", "appdata", ".acme.", "a b", "../x")) {
            assertTrue(!SingleFile.isHome(bad), bad)
            assertFailsWith<IllegalArgumentException>(bad) { SingleFile.homeBlock(bad) }
        }
    }

    private val launcher = if (windows) "probe.exe" else "bin/probe"

    private fun names(directory: Path) = Files.list(directory).use { all -> all.map { it.name }.toList() }.sorted()

    private fun version(program: Path) = "probe-${SingleFile.key(program)}"

    private fun link(link: Path, to: Path) {
        // A junction, which a person needs no right to make; a symbolic link does.
        if (windows) assertEquals(0, ProcessBuilder("cmd", "/c", "mklink", "/J", link.toString(), to.toString()).redirectErrorStream(true).start().also { it.inputStream.readAllBytes() }.waitFor())
        else Files.createSymbolicLink(link, to)
        assertTrue(Files.exists(link, LinkOption.NOFOLLOW_LINKS))
    }

    /** The app of the version [version] as a program in [directory] of the scratch, which unpacks into [home]. */
    private fun program(directory: String, version: String, home: String? = ".acme", file: String = "probe"): Path {
        val out = scratch.resolve(directory).createDirectories().resolve(if (windows) "$file.exe" else file)
        SingleFile.write(app(version), launcher, out, "acme", home = home)
        return out
    }

    private fun process(command: List<String>, home: Path = this.home): Process = ProcessBuilder(command).redirectErrorStream(true).also {
        it.environment()[if (windows) "USERPROFILE" else "HOME"] = home.toString()
        it.environment().remove("DISPLAY")
    }.start()

    /** Runs [program], which ends with [code]. */
    private fun run(program: Path, code: Int = 0, home: Path = this.home) {
        val run = process(listOf(program.toString(), "$code"), home)
        val said = run.inputStream.bufferedReader().readText()
        assertTrue(run.waitFor(60, TimeUnit.SECONDS), "$program does not end")
        assertEquals(code, run.exitValue(), said)
    }

    /** Starts [program], which runs until [end]. */
    private fun start(program: Path): Process {
        val until = scratch.resolve("until")
        val started = scratch.resolve("until.started")
        Files.deleteIfExists(until)
        Files.deleteIfExists(started)
        val run = process(listOf(program.toString(), "wait", until.toString())).also { waiting += it }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
        while (!started.exists()) {
            assertTrue(run.isAlive && System.nanoTime() < deadline, "$program does not run")
            Thread.sleep(20)
        }
        return run
    }

    private fun end(run: Process) {
        scratch.resolve("until").writeText("")
        assertTrue(run.waitFor(60, TimeUnit.SECONDS))
        assertEquals(0, run.exitValue())
    }

    /** The app's directory at [version]: it ends with the code it is given, or runs until the file it is given is there. */
    private fun app(version: String): Path {
        val directory = scratch.resolve("app-$version")
        if (directory.exists()) return directory
        if (windows) {
            javaApp.toFile().copyRecursively(directory.toFile())
        } else {
            directory.resolve("bin").createDirectories()
            directory.resolve(launcher).writeText(
                "#!/bin/sh\nif [ \"\$1\" = wait ]; then : > \"\$2.started\"; while [ ! -e \"\$2\" ]; do sleep 0.05; done; exit 0; fi\nexit \$1\n",
            )
            Files.setPosixFilePermissions(directory.resolve(launcher), PosixFilePermissions.fromString("rwxr-xr-x"))
        }
        directory.resolve("version").writeText(version)
        return directory
    }

    private companion object {
        /** On Windows a Java app as jpackage lays one out, made once: its runtime this JDK's java.base alone. */
        val javaApp: Path by lazy {
            val scratch = Files.createTempDirectory("toolkit-single-home-java")
            Runtime.getRuntime().addShutdownHook(Thread { scratch.toFile().deleteRecursively() })
            val directory = scratch.resolve("app")
            val app = directory.resolve("app").createDirectories()
            val source = scratch.resolve("Probe.java")
            source.writeText(
                """
                import java.nio.file.*;
                public class Probe {
                    public static void main(String[] a) throws Exception {
                        if (!a[0].equals("wait")) System.exit(Integer.parseInt(a[0]));
                        Files.createFile(Path.of(a[1] + ".started"));
                        while (!Files.exists(Path.of(a[1]))) Thread.sleep(20);
                    }
                }
                """.trimIndent(),
            )
            val classes = scratch.resolve("classes")
            assertEquals(0, java.util.spi.ToolProvider.findFirst("javac").orElseThrow().run(System.out, System.err, "-d", classes.toString(), source.toString()))
            java.util.jar.JarOutputStream(Files.newOutputStream(app.resolve("probe.jar"))).use { jar ->
                jar.putNextEntry(java.util.jar.JarEntry("Probe.class"))
                jar.write(Files.readAllBytes(classes.resolve("Probe.class")))
                jar.closeEntry()
            }
            app.resolve("probe.cfg").writeText("[Application]\napp.classpath=\$APPDIR\\probe.jar\napp.mainclass=Probe\n\n[JavaOptions]\n")
            assertEquals(
                0,
                java.util.spi.ToolProvider.findFirst("jlink").orElseThrow().run(
                    System.out, System.err, "--add-modules", "java.base", "--strip-debug", "--no-header-files", "--no-man-pages",
                    "--output", directory.resolve("runtime").toString(),
                ),
            )
            Files.copy(Path.of(System.getProperty("java.home"), "bin", "java.exe"), directory.resolve("probe.exe"))
            directory
        }
    }
}
