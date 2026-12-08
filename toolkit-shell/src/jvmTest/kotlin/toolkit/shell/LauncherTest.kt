package toolkit.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The program an app's files open with is the single file people start it by, never the directory it unpacked. */
class LauncherTest {
    @Test
    fun aSingleFileNamesItselfForTheAppItUnpacked() {
        val windows = "D:\\Apps\\moonshine-ide.exe"
        assertEquals(windows, Launcher.singleFileOf(windows, "D:\\Apps\\apps\\moonshine-ide-0123\\MOONSHINE-IDE.exe", "Windows 11"))
        val linux = "/home/x/apps/moonshine-ide"
        assertEquals(linux, Launcher.singleFileOf(linux, "/home/x/apps/apps/moonshine-ide-0123/bin/moonshine-ide", "Linux"))
    }

    @Test
    fun anotherAppsSingleFileIsNotThisOnes() {
        // A program the IDE starts inherits its variable.
        assertNull(Launcher.singleFileOf("D:\\Apps\\moonshine-ide.exe", "D:\\Apps\\apps\\moonshine-0123\\moonshine.exe", "Windows 11"))
        assertNull(Launcher.singleFileOf("D:\\Apps\\moonshine-ide.exe", null, "Windows 11"))
        assertNull(Launcher.singleFileOf("/Applications/moonshine-ide", "/Applications/moonshine-ide", "Mac OS X"))
    }
}
