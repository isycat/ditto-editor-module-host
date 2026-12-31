package toolkit.packaging

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.TimeUnit
import kotlin.io.path.isRegularFile
import kotlin.io.path.relativeTo
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A single-file app unpacks beside itself as it was written, each file's bytes, permissions and modified time, and runs
 * (Linux, whose app here is a script); one whose carried bytes changed on the way is refused and leaves nothing behind
 * (Linux and Windows). Run on the system whose launcher the build makes.
 */
class SingleFileUnpackTest {
    private val scratch: Path = Files.createTempDirectory("toolkit-single-unpack")
    private val linux = PackageSystem.host() == PackageSystem.LINUX
    private val windows = PackageSystem.host() == PackageSystem.WINDOWS

    @AfterTest
    fun cleanUp() {
        scratch.toFile().deleteRecursively()
    }

    @Test
    fun anAppUnpacksAsItWasWrittenAndRuns() {
        if (!linux) return
        val directory = app()
        val program = single(directory)
        val run = ProcessBuilder(program.toString()).redirectErrorStream(true).start()
        val said = run.inputStream.bufferedReader().readText()
        assertTrue(run.waitFor(60, TimeUnit.SECONDS))
        assertEquals(0, run.exitValue(), said)
        assertEquals("ran\n", said)
        val unpacked = Files.list(scratch.resolve("out/apps")).use { all -> all.filter { it.fileName.toString().startsWith("probe-") && Files.isDirectory(it) }.toList() }.single()
        val files = Files.walk(directory).use { all -> all.filter { it.isRegularFile() }.toList() }
        for (file in files) {
            val copy = unpacked.resolve(file.relativeTo(directory).toString())
            assertContentEquals(Files.readAllBytes(file), Files.readAllBytes(copy), "$file")
            assertEquals(Files.getPosixFilePermissions(file), Files.getPosixFilePermissions(copy), "$file")
            assertEquals(Files.getLastModifiedTime(file), Files.getLastModifiedTime(copy), "$file")
        }
        // Its files and the launcher's mark that it is whole, written after them (no rename of the finished directory).
        assertTrue(Files.isRegularFile(unpacked.resolve(".unpacked")), "the mark that it is whole")
        assertEquals(files.size + 1, Files.walk(unpacked).use { all -> all.filter { it.isRegularFile() }.count() }.toInt())
    }

    @Test
    fun aDirectoryWithoutTheMarkIsUnpackedAgain() {
        if (!linux) return
        val program = single(app())
        fun run(): String {
            val run = ProcessBuilder(program.toString()).redirectErrorStream(true).start()
            val said = run.inputStream.bufferedReader().readText()
            assertTrue(run.waitFor(60, TimeUnit.SECONDS))
            assertEquals(0, run.exitValue(), said)
            return said
        }
        run()
        val apps = scratch.resolve("out/apps")
        val unpacked = Files.list(apps).use { all -> all.filter { it.fileName.toString().startsWith("probe-") && Files.isDirectory(it) }.toList() }.single()
        // A run stopped after some of its files: no mark, and a file that is not the app's among them.
        Files.delete(unpacked.resolve(".unpacked"))
        val stray = unpacked.resolve("stray")
        Files.writeString(stray, "left by a stopped unpack")
        assertEquals("ran\n", run())
        assertTrue(Files.isRegularFile(unpacked.resolve(".unpacked")), "marked again")
        assertTrue(!Files.exists(stray), "what a stopped unpack left is gone")
    }

    @Test
    fun anAppWhoseBytesChangedIsRefusedAndLeavesNothing() {
        if (!linux && !windows) return
        val program = single(app())
        // A byte in the middle of the large file's data, where only the digest can tell.
        val bytes = Files.readAllBytes(program)
        val at = bytes.size - 64 - 2_000_000
        bytes[at] = (bytes[at].toInt() xor 1).toByte()
        Files.write(program, bytes)
        val run = ProcessBuilder(program.toString()).redirectErrorStream(true).start()
        val said = run.inputStream.bufferedReader().readText()
        assertTrue(run.waitFor(60, TimeUnit.SECONDS))
        assertEquals(70, run.exitValue(), said)
        assertTrue("damaged" in said, said)
        val left = Files.list(scratch.resolve("out/apps")).use { all -> all.filter { it.fileName.toString().startsWith("probe-") && Files.isDirectory(it) }.toList() }
        assertEquals(emptyList(), left)
    }

    @Test
    fun aRunThatEndsWellLeavesNoRecordEvenIfItWroteToItsErrorsAndOneThatEndsBadlyDoes() {
        if (!windows) return
        val program = single(javaApp(), "probe.exe")
        val records = scratch.resolve("out/apps/launches/probe")
        // Started as a click starts it, with no standard handles of its own (the launcher then keeps what the app writes to
        // its standard error), by the shell; the probe has no window.
        fun run(code: Int) {
            val shell = ProcessBuilder(
                "powershell.exe", "-NoProfile", "-NonInteractive", "-Command",
                "exit (Start-Process -FilePath '$program' -ArgumentList $code -WindowStyle Hidden -Wait -PassThru).ExitCode",
            ).redirectErrorStream(true).start()
            val said = shell.inputStream.bufferedReader().readText()
            assertTrue(shell.waitFor(60, TimeUnit.SECONDS))
            assertEquals(code, shell.exitValue(), said)
        }
        fun kept() = if (Files.isDirectory(records)) Files.list(records).use { all -> all.map { it.fileName.toString() }.toList() }.sorted() else emptyList()
        // It writes to its standard error and ends well: nothing is kept.
        run(0)
        assertEquals(emptyList(), kept())
        // It writes to its standard error and ends with 3: how it ended and what it said are kept.
        run(3)
        val kept = kept()
        assertEquals(2, kept.size, "$kept")
        val stderr = kept.single { it.endsWith(".stderr.txt") }
        assertTrue("probe says" in Files.readString(records.resolve(stderr)), stderr)
    }

    @Test
    fun aLauncherThatIsKilledLeavesTheRecordOfItsRun() {
        // On Windows the launcher is a program: what it writes there is checked above, by the same record's end; for macOS
        // no single-file app is written.
        if (!linux) return
        val directory = app()
        Files.writeString(directory.resolve(launcher), "#!/bin/sh\n[ \"\$1\" = wait ] && sleep 60\nexit \$1\n")
        val program = single(directory)
        val records = scratch.resolve("out/apps/launches/probe")
        fun kept() = if (Files.isDirectory(records)) Files.list(records).use { all -> all.toList() } else emptyList()
        fun start(argument: String) = ProcessBuilder(program.toString(), argument).start()
        assertEquals(0, start("0").waitFor())
        assertEquals(emptyList(), kept(), "a run that ends well leaves none")
        assertEquals(3, start("3").waitFor())
        assertTrue("exit code 3" in Files.readString(kept().single()))
        Files.delete(kept().single())
        val waiting = start("wait")
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
        while (kept().isEmpty() && System.nanoTime() < deadline) Thread.sleep(20)
        waiting.destroyForcibly().waitFor()
        assertTrue("its launcher ended before it did" in Files.readString(kept().single()))
    }

    @Test
    fun aRunGivenAHomeOfItsOwnLeavesItsRecordThere() {
        if (!linux && !windows) return
        val program = if (windows) scratch.resolve("java/probe.exe").also { SingleFile.write(javaApp(), "probe.exe", it, product = "acme-works") } else {
            val directory = app()
            Files.writeString(directory.resolve(launcher), "#!/bin/sh\n[ \"\$TOOLKIT_LAUNCH_RECORD\" = \"\$ACME_WORKS_PREFERENCES_HOME/launches/probe/\$PPID.txt\" ] || exit 9\nexit \$1\n")
            Files.createDirectories(directory.resolve("lib/app"))
            Files.writeString(directory.resolve("lib/app/probe.cfg"), "[Application]\n[JavaOptions]\n")
            scratch.resolve("java/probe").also { SingleFile.write(directory, launcher, it, product = "acme-works") }
        }
        fun kept(records: Path) = if (Files.isDirectory(records)) Files.list(records).use { all -> all.map { it.fileName.toString() }.toList() } else emptyList()
        val home = scratch.resolve("given home")
        val run = ProcessBuilder(program.toString(), "3").redirectErrorStream(true).also { it.environment()["ACME_WORKS_PREFERENCES_HOME"] = home.toString() }.start()
        val said = run.inputStream.bufferedReader().readText()
        assertTrue(run.waitFor(60, TimeUnit.SECONDS))
        assertEquals(3, run.exitValue(), said)
        val records = home.resolve("launches/probe")
        assertTrue(kept(records).any { it.endsWith(".txt") && "exit code" in Files.readString(records.resolve(it)) }, "${kept(records)}")
        // The person's own runs' directory holds nothing of it.
        assertEquals(emptyList(), kept(program.resolveSibling("apps/launches/probe")))
    }

    @Test
    fun aProgramPackedSmallestUnpacksAlike() {
        if (!linux) return
        val directory = app()
        // More than a block, as varied as text, which the highest level looks a whole block back in.
        val words = Random(3).let { random -> List(4000) { random.nextLong().toString(36) } }
        val varied = Random(5).let { random -> buildString { while (length < SingleFile.BLOCK + 500_000) append(words[random.nextInt(words.size)]).append(' ') } }
        Files.writeString(directory.resolve("lib/varied.txt"), varied)
        val usual = Files.size(single(directory))
        val out = Files.createDirectories(scratch.resolve("smallest")).resolve("probe")
        SingleFile.write(directory, launcher, out, "probe", level = SingleFile.SMALLEST)
        assertTrue(Files.size(out) < usual, "${Files.size(out)} bytes, $usual at the usual level")
        val run = ProcessBuilder(out.toString()).redirectErrorStream(true).start()
        assertEquals("ran", run.inputStream.bufferedReader().readText().trim())
        assertTrue(run.waitFor(60, TimeUnit.SECONDS))
        val unpacked = out.resolveSibling("apps/probe-${SingleFile.key(out)}")
        for (file in Files.walk(directory).use { all -> all.filter { Files.isRegularFile(it) }.toList() }) {
            assertEquals(-1L, Files.mismatch(file, unpacked.resolve(directory.relativize(file).toString())), "$file")
        }
    }

    @Test
    fun aCommandBesideTheAppLeavesNoRecordHoweverItEnds() {
        if (!linux && !windows) return
        val directory = app()
        val command = if (windows) "probe-cli.exe" else "bin/probe-cli"
        if (windows) {
            Files.copy(Path.of(System.getenv("SystemRoot"), "System32", "cmd.exe"), directory.resolve(command))
        } else {
            Files.writeString(directory.resolve(command), "#!/bin/sh\nexit \$1\n")
            Files.setPosixFilePermissions(directory.resolve(command), PosixFilePermissions.fromString("rwxr-xr-x"))
        }
        val companion = SingleFile.writeCompanion(directory, command, single(directory))
        for (code in listOf(0, 1, 2)) {
            val run = ProcessBuilder(listOf(companion.toString()) + if (windows) listOf("/c", "exit", "$code") else listOf("$code")).redirectErrorStream(true).start()
            val said = run.inputStream.bufferedReader().readText()
            assertTrue(run.waitFor(60, TimeUnit.SECONDS))
            assertEquals(code, run.exitValue(), said)
        }
        // Its exit code went to its caller: kept as well, each call that answered no would leave a file.
        val records = scratch.resolve("out/apps/launches/probe")
        assertEquals(emptyList(), if (Files.isDirectory(records)) Files.list(records).use { all -> all.map { it.fileName.toString() }.toList() } else emptyList())
    }

    /**
     * A Java app as jpackage lays one out (probe.exe, app/probe.cfg, app/probe.jar, runtime), its runtime this JDK's
     * java.base only, its main writing to its standard error and ending with the code it is given.
     */
    private fun javaApp(): Path {
        val directory = scratch.resolve("java-app")
        val app = directory.resolve("app")
        Files.createDirectories(app)
        val sources = scratch.resolve("probe-src")
        Files.createDirectories(sources)
        Files.writeString(sources.resolve("Probe.java"), "public class Probe { public static void main(String[] a) { System.err.println(\"probe says\"); System.exit(Integer.parseInt(a[0])); } }")
        val classes = scratch.resolve("probe-classes")
        val javac = java.util.spi.ToolProvider.findFirst("javac").orElseThrow()
        assertEquals(0, javac.run(System.out, System.err, "-d", classes.toString(), sources.resolve("Probe.java").toString()))
        java.util.jar.JarOutputStream(Files.newOutputStream(app.resolve("probe.jar"))).use { jar ->
            jar.putNextEntry(java.util.jar.JarEntry("Probe.class"))
            jar.write(Files.readAllBytes(classes.resolve("Probe.class")))
            jar.closeEntry()
        }
        Files.writeString(app.resolve("probe.cfg"), "[Application]\napp.classpath=\$APPDIR\\probe.jar\napp.mainclass=Probe\n\n[JavaOptions]\n")
        val jlink = java.util.spi.ToolProvider.findFirst("jlink").orElseThrow()
        assertEquals(0, jlink.run(System.out, System.err, "--add-modules", "java.base", "--strip-debug", "--no-header-files", "--no-man-pages", "--output", directory.resolve("runtime").toString()))
        Files.copy(Path.of(System.getProperty("java.home"), "bin", "java.exe"), directory.resolve("probe.exe"))
        return directory
    }

    /** The app's launcher in its directory: on Windows a program, never run, as the refused app never starts. */
    private val launcher = if (windows) "probe.exe" else "bin/probe"

    /** An app directory: its launcher a script, a large file of random bytes over several of the launcher's chunks, small ones nested. */
    private fun app(): Path {
        val directory = scratch.resolve("app")
        Files.createDirectories(directory.resolve("bin"))
        Files.createDirectories(directory.resolve("lib/deep"))
        val script = directory.resolve(launcher)
        if (windows) {
            // A program, whose resources the single file takes on: this Java's.
            Files.copy(Path.of(System.getProperty("java.home"), "bin", "java.exe"), script)
        } else {
            Files.writeString(script, "#!/bin/sh\necho ran\n")
            Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwxr-xr-x"))
        }
        Files.write(directory.resolve("lib/large.bin"), Random(7).nextBytes(5_000_003))
        Files.writeString(directory.resolve("lib/deep/small.txt"), "small")
        // One that is carried compressed, larger than the launcher's chunk.
        Files.writeString(directory.resolve("lib/deep/text.txt"), (0 until 200_000).joinToString("\n") { "line $it of the text" })
        // One whose frame's last output fills the launcher's 1 MiB chunk exactly.
        Files.write(directory.resolve("lib/deep/whole.bin"), ByteArray(2 shl 20) { (it % 7).toByte() })
        // One of three blocks, written side by side: two carried compressed, the shorter last as it is.
        val random = Random(11)
        Files.write(directory.resolve("lib/blocks.bin"), ByteArray(2 * SingleFile.BLOCK + 70_001) { if (it < 2 * SingleFile.BLOCK) (it % 11).toByte() else random.nextInt().toByte() })
        Files.write(directory.resolve("lib/empty"), ByteArray(0))
        Files.setLastModifiedTime(directory.resolve("lib/large.bin"), FileTime.fromMillis(1_700_000_000_123L))
        return directory
    }

    private fun single(directory: Path, launcher: String = this.launcher): Path {
        val out = scratch.resolve(if (windows) "out/probe.exe" else "out/probe")
        Files.createDirectories(out.parent)
        SingleFile.write(directory, launcher, out, "probe")
        return out
    }
}
