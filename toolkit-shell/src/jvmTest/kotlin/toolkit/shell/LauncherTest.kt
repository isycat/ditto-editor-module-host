package toolkit.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The program an app's files open with is the single file people start it by, never the directory it unpacked. */
class LauncherTest {
    @Test
    fun aSingleFileNamesItselfForTheAppItUnpacked() {
        val windows = "D:\\Apps\\sample-ide.exe"
        assertEquals(windows, Launcher.singleFileOf(windows, "D:\\Apps\\apps\\sample-ide-0123\\SAMPLE-IDE.exe", "Windows 11"))
        val linux = "/home/x/apps/sample-ide"
        assertEquals(linux, Launcher.singleFileOf(linux, "/home/x/apps/apps/sample-ide-0123/bin/sample-ide", "Linux"))
    }

    @Test
    fun anotherAppsSingleFileIsNotThisOnes() {
        // A program the IDE starts inherits its variable.
        assertNull(Launcher.singleFileOf("D:\\Apps\\sample-ide.exe", "D:\\Apps\\apps\\sample-0123\\sample.exe", "Windows 11"))
        assertNull(Launcher.singleFileOf("D:\\Apps\\sample-ide.exe", null, "Windows 11"))
        assertNull(Launcher.singleFileOf("/Applications/sample-ide", "/Applications/sample-ide", "Mac OS X"))
    }
}
