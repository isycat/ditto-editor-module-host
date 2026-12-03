package toolkit.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Each app's taskbar id is the company's and its launcher's name, and nothing calls into Windows elsewhere. */
class AppUserModelTest {
    @Test
    fun anAppsIdIsTheCompanyAndItsLaunchersName() {
        assertEquals("isycat.moonshine", AppUserModel.forLauncher("""D:\w\moonshine-engine\build\package\moonshine\moonshine.exe""", "isycat"))
        assertEquals("isycat.moonshine-plants", AppUserModel.forLauncher("""C:\Users\a\AppData\Local\moonshine\apps\moonshine-plants-52f7\moonshine-plants.exe""", "isycat"))
        assertEquals("isycat.moonshine-ide", AppUserModel.forLauncher("""C:\Apps\Moonshine-IDE.exe""", "isycat"))
        // Linux's jpackage launchers, in bin and with no extension.
        assertEquals("isycat.moonshine-plants", AppUserModel.forLauncher("/home/a/moonshine-linux/moonshine-plants/bin/moonshine-plants", "isycat"))
        assertEquals("isycat.moonshine", AppUserModel.forLauncher("/opt/moonshine/bin/moonshine", "isycat"))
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
