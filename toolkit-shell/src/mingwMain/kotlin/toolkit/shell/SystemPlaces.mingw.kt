@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.shell

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.windows.DRIVE_CDROM
import platform.windows.DRIVE_FIXED
import platform.windows.DRIVE_RAMDISK
import platform.windows.DRIVE_REMOTE
import platform.windows.DRIVE_REMOVABLE
import platform.windows.GetDriveTypeW
import platform.windows.GetProcAddress
import platform.windows.GetVolumeInformationW
import platform.windows.LoadLibraryW
import platform.windows.WCHARVar
import toolkit.files.Disk
import toolkit.files.FilePath

internal actual fun thisSystemsPlaces(): SystemPlaces = WindowsPlaces

// GetDriveTypeW tells a network's drive from the others (WindowsPlaces): nothing asks for a file system's type.
internal actual fun fileSystemType(path: FilePath): String = ""

/**
 * Windows' places in a native program, as the JVM's: home's usual directories where the shell keeps them
 * (SHGetKnownFolderPath), so a desktop moved to OneDrive or another drive is the one listed; then the drives as their
 * type says (GetDriveTypeW), each named as Explorer names it ("Data (D:)"), network ones by their letter.
 */
object WindowsPlaces : SystemPlaces {
    override fun usual(): List<SystemPlace> = SystemPlaces.existing(
        listOfNotNull(
            known("5E6C858F-0E22-4760-9AFE-EA3317B67173", "Home", SystemPlace.Kind.HOME),
            known("B4BFCC3A-DB2C-424C-B029-7FE99A87C641", "Desktop", SystemPlace.Kind.DESKTOP),
            known("FDD39AD0-238F-46AF-ADB4-6C85480369C7", "Documents", SystemPlace.Kind.DOCUMENTS),
            known("374DE290-123F-4565-9164-39C4925E467B", "Downloads", SystemPlace.Kind.DOWNLOADS),
            known("33E28130-4E1E-4676-835A-98395C3BC3BB", "Pictures", SystemPlace.Kind.PICTURES),
            known("4BD8D571-6D19-48D3-BE97-422220080E43", "Music", SystemPlace.Kind.MUSIC),
            known("18989B1D-99B5-455B-841C-AB7C74E4DDFC", "Videos", SystemPlace.Kind.VIDEOS),
        ),
    )

    override fun volumes(): List<SystemPlace> = Disk.roots().mapNotNull { root ->
        val letter = root.text.removeSuffix("/")
        val kind = when (GetDriveTypeW("$letter\\").toInt()) {
            DRIVE_FIXED, DRIVE_RAMDISK -> SystemPlace.Kind.DRIVE
            DRIVE_REMOVABLE, DRIVE_CDROM -> SystemPlace.Kind.REMOVABLE
            DRIVE_REMOTE -> SystemPlace.Kind.NETWORK
            else -> return@mapNotNull null
        }
        // A disc drive with no disc has no label to read, and shows by letter. A network drive shows by letter too: reading
        // its label waits on its server, which may be away, and holds up every other drive listed.
        val label = if (kind == SystemPlace.Kind.NETWORK) null else labelOf("$letter\\")
        SystemPlace(if (label != null) "$label ($letter)" else letter, root, kind)
    }.sortedBy { it.kind }

    private fun labelOf(root: String): String? = memScoped {
        val name = allocArray<WCHARVar>(LABEL)
        // An empty drive answers with an error, not with Windows' own window asking for a disc.
        val before = alloc<kotlinx.cinterop.UIntVar>()
        platform.windows.SetThreadErrorMode(platform.windows.SEM_FAILCRITICALERRORS.convert(), before.ptr)
        val read = GetVolumeInformationW(root, name, LABEL.convert(), null, null, null, null, 0u) != 0
        platform.windows.SetThreadErrorMode(before.value, null)
        if (read) name.toKString().takeIf { it.isNotBlank() } else null
    }

    /** The directory the shell knows by [id], as SHGetKnownFolderPath answers; null where it has none. */
    private fun known(id: String, name: String, kind: SystemPlace.Kind): SystemPlace? = memScoped {
        val ask = pathOf ?: return null
        val free = freeText ?: return null
        val found = alloc<COpaquePointerVar>()
        val answer = ask(guid(id, allocArray(16)), 0u, null, found.ptr)
        val text = found.value
        try {
            if (answer != 0 || text == null) null else SystemPlace(name, FilePath.of(text.reinterpret<UShortVar>().toKString()), kind)
        } finally {
            free(text)
        }
    }

    /** [id] as the 16 bytes of a GUID: its first three groups little-endian, the rest as written. */
    private fun guid(id: String, into: CPointer<ByteVar>): CPointer<ByteVar> {
        val bytes = id.replace("-", "").chunked(2).map { it.toInt(16).toByte() }
        for ((at, from) in listOf(3, 2, 1, 0, 5, 4, 7, 6, 8, 9, 10, 11, 12, 13, 14, 15).withIndex()) into[at] = bytes[from]
        return into
    }

    // Found as they are first asked for, so no program links the shell for a picker it may never show.
    private val pathOf by lazy {
        GetProcAddress(LoadLibraryW("shell32.dll"), "SHGetKnownFolderPath")
            ?.reinterpret<CFunction<(COpaquePointer?, UInt, COpaquePointer?, COpaquePointer?) -> Int>>()
    }
    private val freeText by lazy { GetProcAddress(LoadLibraryW("ole32.dll"), "CoTaskMemFree")?.reinterpret<CFunction<(COpaquePointer?) -> Unit>>() }

    /** The longest label a volume has, with its end. */
    private const val LABEL = 261
}
