@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.toKString
import platform.posix.chmod
import platform.posix.fclose
import platform.posix.fgets
import platform.posix.fopen
import platform.posix.fputs
import platform.posix.getenv
import platform.posix.getpid
import platform.posix.mkdir
import platform.posix.setenv
import platform.posix.usleep
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.memScoped
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Linux file manager call as the system runs it: `dbus-send` and `xdg-open` stood in for by scripts on the PATH that
 * write what they were given, so the test starts no file manager.
 */
class FileManagerLinuxTest {
    private val dir = "/tmp/toolkit-shell-test-${getpid()}"
    private val said = "$dir/said"
    private var path: String? = null

    @BeforeTest
    fun programs() {
        mkdir(dir, 0x1edu)
        platform.posix.remove(said)
        path = getenv("PATH")?.toKString()
        setenv("PATH", "$dir:${path.orEmpty()}", 1)
    }

    @AfterTest
    fun restore() {
        setenv("PATH", path.orEmpty(), 1)
    }

    private fun program(name: String, exit: Int) = write("$dir/$name", "#!/bin/sh\necho \"$name \$*\" >> $said\nexit $exit\n").also {
        chmod("$dir/$name", 0x1edu)
    }

    private fun write(file: String, text: String) {
        val out = fopen(file, "w")!!
        fputs(text, out)
        fclose(out)
    }

    private fun lines(): List<String> = memScoped {
        val file = fopen(said, "r") ?: return emptyList()
        val buffer = allocArray<ByteVar>(4096)
        val out = ArrayList<String>()
        while (fgets(buffer, 4096, file) != null) out += buffer.toKString().trimEnd('\n')
        fclose(file)
        out
    }

    @Test
    fun aFileIsShownSelectedOverDBus() {
        program("dbus-send", 0)
        program("xdg-open", 0)
        write("$dir/a b.txt", "x")
        assertTrue(showInFileManager("$dir/a b.txt"))
        val line = lines().single()
        assertTrue(line.startsWith("dbus-send --session --print-reply --dest=org.freedesktop.FileManager1"), line)
        assertTrue(line.endsWith("array:string:file://$dir/a%20b.txt string:"), line)
    }

    @Test
    fun withoutAFileManagerOnTheBusItsDirectoryOpens() {
        program("dbus-send", 1)
        program("xdg-open", 0)
        write("$dir/c.txt", "x")
        assertTrue(showInFileManager("$dir/c.txt"))
        assertEquals("xdg-open $dir", lines().last())
    }

    @Test
    fun aDirectoryOpens() {
        program("dbus-send", 0)
        program("xdg-open", 0)
        mkdir("$dir/d", 0x1edu)
        assertTrue(showInFileManager("$dir/d"))
        assertEquals(listOf("xdg-open $dir/d"), lines().takeLast(1))
    }

    @Test
    fun nothingStartedSaysSo() {
        program("dbus-send", 1)
        program("xdg-open", 3)
        write("$dir/e.txt", "x")
        assertEquals(false, showInFileManager("$dir/e.txt"))
    }

    /** What the stand-in programs wrote once there are [count] lines of it: what a program left running writes later. */
    private fun linesOnce(count: Int): List<String> {
        repeat(100) {
            lines().takeIf { it.size >= count }?.let { return it }
            usleep(50_000u)
        }
        return lines()
    }

    @Test
    fun aProgramIsStartedWithItsWordsAndLeftRunning() {
        write("$dir/editor", "#!/bin/sh\nsleep 0.3\necho \"editor in $(pwd): $1|$2|$3\" >> $said\n")
        chmod("$dir/editor", 0x1edu)
        mkdir("$dir/a project", 0x1edu)
        assertEquals(null, startOrWhy(listOf("editor", "--line", "12", "$dir/a b.kt"), "$dir/a project"))
        assertEquals(emptyList(), lines(), "the program is not waited for")
        assertEquals(listOf("editor in $dir/a project: --line|12|$dir/a b.kt"), linesOnce(1))
    }

    @Test
    fun aProgramStartedWithoutADirectoryRunsInTheProgramsOwn() {
        write("$dir/editor", "#!/bin/sh\necho \"editor: $1\" >> $said\n")
        chmod("$dir/editor", 0x1edu)
        assertEquals(null, startOrWhy(listOf("$dir/editor", "x; echo y \$HOME `id`"), null))
        assertEquals(listOf("editor: x; echo y \$HOME `id`"), linesOnce(1))
    }

    @Test
    fun aProgramThatIsNotThereIsSaid() {
        assertEquals("Could not start no-such-editor: there is no such program", startOrWhy(listOf("no-such-editor", "a.kt"), null))
        write("$dir/notes.txt", "no program")
        assertEquals("Could not start $dir/notes.txt: there is no such program", startOrWhy(listOf("$dir/notes.txt"), null))
        assertEquals("There is no program to start", startOrWhy(emptyList(), null))
    }

    @Test
    fun aDirectoryThatIsNotThereStartsNothing() {
        program("editor", 0)
        assertEquals("Could not start editor: there is no directory $dir/none", startOrWhy(listOf("editor"), "$dir/none"))
        assertEquals(emptyList(), lines())
    }
}
