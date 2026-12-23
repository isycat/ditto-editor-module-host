package toolkit.shell

import org.junit.Assume
import java.nio.file.Files
import toolkit.files.path
import toolkit.files.shown
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Windows' places as the system has them, on Windows itself (elsewhere it is skipped): home and its known directories where
 * the shell keeps them, each there; the system's drive listed by Explorer's name for it; drives in kind order.
 */
class WindowsPlacesTest {
    private val windows = System.getProperty("os.name").orEmpty().startsWith("Windows")

    @Test
    fun homeAndItsKnownDirectoriesAreWhereTheShellKeepsThem() {
        Assume.assumeTrue("Windows' known directories", windows)
        val usual = WindowsPlaces.usual()
        val home = usual.firstOrNull { it.kind == SystemPlace.Kind.HOME }
        assertEquals(System.getProperty("user.home").lowercase(), home?.directory?.shown?.lowercase(), "home is the profile directory: $usual")
        for (place in usual) assertTrue(Files.isDirectory(place.directory.path), "listed only where it is: $place")
        assertTrue(usual.any { it.kind == SystemPlace.Kind.DOCUMENTS }, "documents, wherever moved to: $usual")
    }

    @Test
    fun theSystemDriveIsListedAsExplorerNamesIt() {
        Assume.assumeTrue("Windows' drives", windows)
        val volumes = WindowsPlaces.volumes()
        val system = System.getenv("SystemDrive") ?: "C:"
        val drive = volumes.firstOrNull { it.directory.shown.equals("$system\\", ignoreCase = true) }
        assertEquals(SystemPlace.Kind.DRIVE, drive?.kind, "the system drive is a fixed drive: $volumes")
        assertTrue(drive!!.name == system || drive.name.endsWith(" ($system)"), "named \"Label ($system)\" or by its letter: ${drive.name}")
        assertEquals(volumes.sortedBy { it.kind }, volumes, "drives, then removable, then network")
    }
}
