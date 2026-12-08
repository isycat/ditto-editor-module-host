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
}
