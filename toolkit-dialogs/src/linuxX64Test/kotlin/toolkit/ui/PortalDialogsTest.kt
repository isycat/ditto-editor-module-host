@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui

import kotlinx.cinterop.toKString
import kotlinx.coroutines.runBlocking
import platform.posix.setenv
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import toolkit.files.FilePath
import toolkit.ui.gio.g_free
import toolkit.ui.gio.g_variant_parse
import toolkit.ui.gio.g_variant_print
import toolkit.ui.gio.g_variant_ref_sink
import toolkit.ui.gio.g_variant_unref

class PortalDialogsTest {
    /** With no desktop session to ask, every dialog answers that nothing was chosen, at once, and none waits forever. */
    @Test
    fun noDesktopSessionChoosesNothing() = runBlocking {
        setenv("DBUS_SESSION_BUS_ADDRESS", "unix:path=/nonexistent/toolkit-dialogs-test", 1)
        assertNull(SystemFileDialogs.openFile("Open", null, listOf("*.note"), "Notes"))
        assertEquals(emptyList(), SystemFileDialogs.openFiles("Open", null))
        assertNull(SystemFileDialogs.chooseDirectory("Open a directory", null))
        assertNull(SystemFileDialogs.saveFile("Save", toolkit.files.FilePath.of("/tmp/a.note"), listOf("*.note"), "Notes"))
    }

    /** What the portal is asked for a new file's Save, whole: GLib ends the program over a request built wrong (CODE-5). */
    @Test
    fun aSaveIsAskedOfThePortalWhole() {
        val request = g_variant_ref_sink(
            SystemFileDialogs.request("Save", "ditto1") { SystemFileDialogs.saveOptions(it, FilePath.of("/tmp/it's.note"), listOf("*.note", "*.txt"), "Notes") },
        )
        val text = g_variant_print(request, 0)!!
        assertEquals(
            "('', 'Save', {'handle_token': <'ditto1'>, 'modal': <true>, 'current_folder': <b'/tmp'>, " +
                "'current_name': <\"it's.note\">, 'filters': <[('Notes', [(uint32 0, '*.note'), (0, '*.txt')])]>})",
            text.toKString(),
        )
        g_free(text)
        g_variant_unref(request)
    }

    @Test
    fun theChosenFilesAreReadFromThePortalsAnswer() {
        fun chosen(answer: String): List<String> {
            val value = g_variant_parse(null, answer, null, null, null)!!
            return chosenPaths(value).map { it.text }.also { g_variant_unref(value) }
        }
        assertEquals(listOf("/tmp/a b.txt", "/tmp/c.txt"), chosen("(uint32 0, {'uris': <['file:///tmp/a%20b.txt', 'file:///tmp/c.txt']>})"))
        assertEquals(emptyList(), chosen("(uint32 1, @a{sv} {})"), "cancelled")
    }
}
