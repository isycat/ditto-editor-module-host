package toolkit.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Each app's taskbar id is the company's and its launcher's name, and nothing calls into Windows elsewhere. */
class AppUserModelTest {
    @Test
    fun anAppsIdIsTheCompanyAndItsLaunchersName() {
        assertEquals("isycat.moonshine", AppUserModel.forLauncher("""D:\workspace\moonshine-engine\build\package\moonshine\moonshine.exe""", "isycat"))
        assertEquals("isycat.moonshine-plants", AppUserModel.forLauncher("""C:\Users\a\AppData\Local\moonshine\apps\moonshine-plants-52f7\moonshine-plants.exe""", "isycat"))
        assertEquals("isycat.moonshine-ide", AppUserModel.forLauncher("""C:\Apps\Moonshine-IDE.exe""", "isycat"))
        // Linux's jpackage launchers, in bin and with no extension.
        assertEquals("isycat.moonshine-plants", AppUserModel.forLauncher("/home/a/moonshine-linux/moonshine-plants/bin/moonshine-plants", "isycat"))
        assertEquals("isycat.moonshine", AppUserModel.forLauncher("/opt/moonshine/bin/moonshine", "isycat"))
    }

    /** A single-file app's Java runs in the file's own process, which claims no id: Windows groups it by that program. */
    @Test
    fun theSingleFilesOwnProcessIsKnownByItsPath() {
        assertTrue(AppUserModel.isProgram("""C:\Apps\ditto-ide.exe""", """c:\apps\Ditto-IDE.exe"""))
        assertTrue(AppUserModel.isProgram("""\\?\C:\Apps\ditto-ide.exe""", """C:\Apps\ditto-ide.exe"""))
        assertFalse(AppUserModel.isProgram("""C:\Apps\apps\ditto-ide-0123\ditto-ide.exe""", """C:\Apps\ditto-ide.exe"""), "the directory's launcher is another program")
    }

    @Test
    fun aGamesIdIsItsMakersNeverMoonshines() {
        assertEquals("SnowfallStudio.Snowfall", AppUserModel.forGame("Snowfall Studio", "Snowfall"))
        assertEquals("Snowfall", AppUserModel.forGame("", "Snowfall"), "no company set: the game's name alone")
        assertEquals("Snowfall", AppUserModel.forGame(" !? ", "Snowfall"))
        assertEquals(128, AppUserModel.forGame("a".repeat(200), "Snowfall").length)
    }

    @Test
    fun awayFromWindowsThereIsNoIdAndNothingIsClaimed() {
        if (System.getProperty("os.name").startsWith("Windows")) return
        assertNull(AppUserModel.id)
        AppUserModel.claim()
        AppUserModel.claim("isycat.anything")
        assertNull(AppUserModel.current())
    }

    /** The id claimed is the one Windows then gives the whole process, as it reads it back. Nothing is shown. */
    @Test
    fun windowsGivesTheProcessTheIdItClaims() {
        if (!System.getProperty("os.name").startsWith("Windows")) return
        AppUserModel.claim("isycat.moonshine-test")
        assertEquals("isycat.moonshine-test", AppUserModel.current())
    }
}
