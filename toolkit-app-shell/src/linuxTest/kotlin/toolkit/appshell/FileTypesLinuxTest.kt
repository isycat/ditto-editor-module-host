@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.appshell

import kotlinx.coroutines.runBlocking
import platform.posix.getpid
import toolkit.files.FilePath
import toolkit.files.Product
import toolkit.files.programWindowClass
import toolkit.files.systemFiles
import toolkit.files.walk
import toolkit.shell.FileOpener
import toolkit.shell.FileType
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Linux registration in a data directory of the test's own, with the desktop's programs (xdg-mime and the database
 * updates) stood in for, so no one's associations change.
 */
class FileTypesLinuxTest {
    private val data = FilePath.of("/tmp/toolkit-filetypes-${getpid()}")

    @AfterTest
    fun remove() = runBlocking {
        for (entry in systemFiles.walk(data).reversed()) systemFiles.delete(entry.path)
        systemFiles.delete(data)
    }

    @Test
    fun associatingWritesTheTypeAndItsEntryAndMakesItTheDefaultOnce() {
        runCatching { Product.start("testprod", "testco") }
        val defaults = HashMap<String, String>()
        val ran = ArrayList<List<String>>()
        val system = LinuxNativeFileTypes(data) { command ->
            ran += command
            when {
                command.take(3) == listOf("xdg-mime", "query", "default") -> 0 to defaults[command[3]].orEmpty()
                command.take(2) == listOf("xdg-mime", "default") -> { defaults[command[3]] = command[2]; 0 to "" }
                else -> 0 to ""
            }
        }
        val opener = object : FileOpener {
            override val id = "script"
            override val name = "My IDE"
            override val fileTypes = listOf(FileType("kotl", "kotl script", "text/x-kotl", "com.example.kotl"))
            override val takesDefault = true
        }
        val launcher = FilePath.of("/opt/my ide/ide")

        assertFalse(system.associated(opener, launcher))
        assertTrue(system.associate(opener, launcher).isNotEmpty())

        val entry = "${Product.id}-script.desktop"
        assertEquals(entry, defaults["text/x-kotl"])
        val desktop = runBlocking { systemFiles.read(data.resolve("applications/$entry")).decodeToString() }
        assertTrue("Exec=\"/opt/my ide/ide\" %f\n" in desktop, desktop)
        assertFalse("StartupWMClass" in desktop, "without an icon the windows keep their own: $desktop")
        val mime = runBlocking { systemFiles.read(data.resolve("mime/packages/${Product.id}-script.xml")).decodeToString() }
        assertTrue("<glob pattern=\"*.kotl\"/>" in mime, mime)
        assertTrue(system.associated(opener, launcher))
        val before = ran.count { it.first().startsWith("update-") }
        assertTrue(system.associate(opener, launcher).isEmpty())
        assertEquals(before, ran.count { it.first().startsWith("update-") })
    }

    @Test
    fun theEntryNamesTheAppsIconAndItsWindowsClass() {
        runCatching { Product.start("testprod", "testco") }
        val opener = object : FileOpener {
            override val id = "script"
            override val name = "My IDE"
            override val fileTypes = listOf(FileType("kotl", "kotl script", "text/x-kotl", "com.example.kotl"))
            override val takesDefault = false
        }
        val launcher = data.resolve("app/bin/ide")
        // A PNG's start, 128 pixels wide.
        val picture = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13, 73, 72, 68, 82, 0, 0, 0, -128, 0, 0, 0, -128)
        runBlocking { systemFiles.write(data.resolve("app/lib/ide.png"), picture) }
        val system = LinuxNativeFileTypes(data) { 0 to "" }
        system.associate(opener, launcher)

        val name = "${Product.id}-script"
        assertContentEquals(picture, runBlocking { systemFiles.read(data.resolve("icons/hicolor/128x128/apps/$name.png")) })
        val desktop = runBlocking { systemFiles.read(data.resolve("applications/$name.desktop")).decodeToString() }
        assertTrue("\nIcon=$name\n" in desktop, desktop)
        assertEquals("${Product.company}.test", programWindowClass())
        assertTrue("\nStartupWMClass=${programWindowClass()}\n" in desktop, desktop)
        assertTrue(system.associated(opener, launcher))
    }
}
