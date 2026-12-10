@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui

import kotlinx.coroutines.runBlocking
import platform.posix.setenv
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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
}
