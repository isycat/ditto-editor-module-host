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
        assertEquals(files.size, Files.walk(unpacked).use { all -> all.filter { it.isRegularFile() }.count() }.toInt())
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
        Files.write(directory.resolve("lib/empty"), ByteArray(0))
        Files.setLastModifiedTime(directory.resolve("lib/large.bin"), FileTime.fromMillis(1_700_000_000_123L))
        return directory
    }

    private fun single(directory: Path): Path {
        val out = scratch.resolve(if (windows) "out/probe.exe" else "out/probe")
        Files.createDirectories(out.parent)
        SingleFile.write(directory, launcher, out, "probe")
        return out
    }
}
