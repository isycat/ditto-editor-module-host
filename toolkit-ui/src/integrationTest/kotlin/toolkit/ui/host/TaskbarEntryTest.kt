package toolkit.ui.host

import org.junit.Assume
import toolkit.shell.AppUserModel
import java.awt.EventQueue
import javax.swing.JFrame
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * A single-file app's window names the single file as its taskbar entry, as Windows reads it back from the window's
 * shell properties, and names nothing once it closes. The window is made but never shown: nothing comes on the screen.
 */
class TaskbarEntryTest {
    @Test
    fun aWindowNamesTheSingleFileAndClearsItAsItCloses() {
        Assume.assumeTrue("Windows' taskbar", System.getProperty("os.name").startsWith("Windows"))
        val program = """D:\Apps\moonshine-plants.exe"""
        EventQueue.invokeAndWait {
            val frame = JFrame("taskbar entry")
            try {
                // A native window, never shown.
                frame.addNotify()
                TaskbarEntry.name(frame, program, "moonshine-plants", AppUserModel.forLauncher(program))
                assertEquals("\"$program\"", TaskbarEntry.read(frame, TaskbarEntry.RELAUNCH_COMMAND))
                assertEquals("$program,0", TaskbarEntry.read(frame, TaskbarEntry.RELAUNCH_ICON))
                assertEquals("moonshine-plants", TaskbarEntry.read(frame, TaskbarEntry.RELAUNCH_NAME))
                assertEquals("isycat.moonshine-plants", TaskbarEntry.read(frame, TaskbarEntry.ID))
                TaskbarEntry.clear(frame)
                for (number in listOf(TaskbarEntry.RELAUNCH_COMMAND, TaskbarEntry.RELAUNCH_ICON, TaskbarEntry.RELAUNCH_NAME, TaskbarEntry.ID)) {
                    assertNull(TaskbarEntry.read(frame, number), "property $number")
                }
            } finally {
                frame.dispose()
            }
        }
    }

    @Test
    fun aGroupedWindowJoinsItsGroupUnpinnableAndLeavesItAsItCloses() {
        Assume.assumeTrue("Windows' taskbar", System.getProperty("os.name").startsWith("Windows"))
        EventQueue.invokeAndWait {
            val frame = JFrame("taskbar group")
            try {
                frame.addNotify()
                TaskbarEntry.group(frame, AppUserModel.group("plant-editor"))
                assertEquals("isycat.moonshine-plant-editor", TaskbarEntry.read(frame, TaskbarEntry.ID))
                assertEquals(true, TaskbarEntry.read(frame, TaskbarEntry.PREVENT_PINNING))
                TaskbarEntry.clear(frame)
                assertNull(TaskbarEntry.read(frame, TaskbarEntry.ID))
                assertNull(TaskbarEntry.read(frame, TaskbarEntry.PREVENT_PINNING))
            } finally {
                frame.dispose()
            }
        }
    }

    @Test
    fun onLinuxAWindowTakesItsGroupsClassBeforeItIsShown() {
        Assume.assumeTrue("X11", System.getProperty("os.name").startsWith("Linux") && System.getenv("DISPLAY") != null)
        EventQueue.invokeAndWait {
            val frame = JFrame("window class")
            try {
                // Followed before AWT makes its native window, as apps do; the window is never shown.
                TaskbarEntry.follow(frame, AppUserModel.group("plant-editor"))
                frame.addNotify()
                assertEquals("isycat.moonshine-plant-editor", X11Class.read(frame))
            } finally {
                frame.dispose()
            }
        }
    }
}
