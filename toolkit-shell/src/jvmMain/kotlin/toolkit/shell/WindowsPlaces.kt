package toolkit.shell

import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.KnownFolders
import com.sun.jna.platform.win32.Shell32Util
import com.sun.jna.platform.win32.WinBase
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import toolkit.files.FilePath
import toolkit.files.filePath

/**
 * Windows' places: home's usual directories where the shell keeps them (its known directories, SHGetKnownFolderPath, in
 * shell32), so a desktop or documents directory moved to OneDrive or another drive is the one listed, as Explorer lists
 * it; then the drives as their type says (GetDriveTypeW, in kernel32): fixed, removable (USB sticks, card readers,
 * discs), each named as Explorer names it ("Data (D:)"), and network drives mapped to a letter, by their letter.
 */
object WindowsPlaces : SystemPlaces {
    override fun usual(): List<SystemPlace> = SystemPlaces.existing(
        listOfNotNull(
            known(KnownFolders.FOLDERID_Profile, "Home", SystemPlace.Kind.HOME),
            known(KnownFolders.FOLDERID_Desktop, "Desktop", SystemPlace.Kind.DESKTOP),
            known(KnownFolders.FOLDERID_Documents, "Documents", SystemPlace.Kind.DOCUMENTS),
            known(KnownFolders.FOLDERID_Downloads, "Downloads", SystemPlace.Kind.DOWNLOADS),
            known(KnownFolders.FOLDERID_Pictures, "Pictures", SystemPlace.Kind.PICTURES),
            known(KnownFolders.FOLDERID_Music, "Music", SystemPlace.Kind.MUSIC),
            known(KnownFolders.FOLDERID_Videos, "Videos", SystemPlace.Kind.VIDEOS),
        ),
    )

    override fun volumes(): List<SystemPlace> = File.listRoots().mapNotNull { root ->
        val letter = root.path.removeSuffix("\\")
        val kind = when (Kernel32.INSTANCE.GetDriveType(root.path)) {
            WinBase.DRIVE_FIXED, WinBase.DRIVE_RAMDISK -> SystemPlace.Kind.DRIVE
            WinBase.DRIVE_REMOVABLE, WinBase.DRIVE_CDROM -> SystemPlace.Kind.REMOVABLE
            WinBase.DRIVE_REMOTE -> SystemPlace.Kind.NETWORK
            else -> return@mapNotNull null
        }
        // A disc drive with no disc has no label to read, and shows by letter. A network drive shows by letter too: reading
        // its label waits on its server, which may be away, and holds up every other drive listed.
        val label = if (kind == SystemPlace.Kind.NETWORK) null
        else runCatching { Files.getFileStore(root.toPath()).name() }.getOrNull()?.takeIf { it.isNotBlank() }
        SystemPlace(if (label != null) "$label ($letter)" else letter, root.toPath().filePath, kind)
    }.sortedBy { it.kind }

    private fun known(id: Guid.GUID, name: String, kind: SystemPlace.Kind): SystemPlace? =
        runCatching { Shell32Util.getKnownFolderPath(id) }.getOrNull()?.let { SystemPlace(name, FilePath.of(it), kind) }
}

internal actual fun thisSystemsPlaces(): SystemPlaces {
    val os = System.getProperty("os.name").orEmpty()
    return when {
        os.startsWith("Windows") -> WindowsPlaces
        os.startsWith("Mac") -> MacPlaces
        else -> LinuxPlaces()
    }
}

internal actual fun setting(name: String): String? = System.getenv(name)?.takeIf { it.isNotBlank() }

internal actual fun fileSystemType(path: FilePath): String = runCatching { Files.getFileStore(Path.of(path.text)).type() }.getOrDefault("")
