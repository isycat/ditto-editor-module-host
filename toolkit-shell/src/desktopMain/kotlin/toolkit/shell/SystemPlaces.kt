package toolkit.shell

import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.userHome

/** A directory a file picker lists down its side: one of home's usual directories, or a volume, as the system names it. */
class SystemPlace(val name: String, val directory: FilePath, val kind: Kind) {
    enum class Kind { HOME, DESKTOP, DOCUMENTS, DOWNLOADS, PICTURES, MUSIC, VIDEOS, DRIVE, REMOVABLE, NETWORK }

    override fun toString() = "$name ($directory, $kind)"
}

/**
 * The places a file picker lists, as the system's own file dialog lists them: home and its usual directories where the
 * system keeps them (on Windows wherever they were moved, as OneDrive moves the desktop), then the drives, removable
 * volumes and network volumes mounted. Each system answers in its own way ([WindowsPlaces], [LinuxPlaces],
 * [MacPlaces]); every call looks at the disk, so is made off the interface's thread.
 */
interface SystemPlaces {
    /** Home and its usual directories that are there, in the order the system's dialog lists them. */
    fun usual(): List<SystemPlace>

    /** The volumes mounted: the system's own drives, then removable ones, then network ones. */
    fun volumes(): List<SystemPlace>

    companion object {
        /** This system's places. */
        val current: SystemPlaces by lazy { thisSystemsPlaces() }

        /** The directories of [candidates] that are there, each once. */
        internal fun existing(candidates: List<SystemPlace>): List<SystemPlace> =
            candidates.filter { isDirectory(it.directory) }.distinctBy { it.directory }
    }
}

/** The places of the system the program runs on. */
internal expect fun thisSystemsPlaces(): SystemPlaces

/** The environment variable [name], or null where it is not set or says nothing. */
internal expect fun setting(name: String): String?

/** The type of the file system [path] is on, as the system names it (`apfs`, `smbfs`); "" where it does not say. */
internal expect fun fileSystemType(path: FilePath): String

/** The person's home directory; the root where the system names none. */
private fun home(): FilePath = userHome() ?: FilePath.of("/")

private fun isDirectory(path: FilePath): Boolean = runCatching { Disk.kind(path) == FileKind.DIRECTORY }.getOrDefault(false)

/** The lines of the file at [path]; none where it can't be read. */
private fun linesOf(path: FilePath): List<String> = runCatching { Disk.read(path).decodeToString().lines() }.getOrDefault(emptyList())

/** What [directory] holds, by name; nothing where it can't be read. */
private fun childrenOf(directory: FilePath): List<FilePath> = runCatching { Disk.browse(directory) }.getOrDefault(emptyList()).map { it.path }.sorted()

/** File systems reached over a network, as Linux and macOS name their mounts' types. */
internal val NETWORK_FILE_SYSTEMS = setOf(
    "cifs", "smb", "smb2", "smb3", "smbfs", "nfs", "nfs4", "afpfs", "webdav", "davfs", "fuse.sshfs", "sshfs", "fuse.rclone", "9p",
)

/**
 * Linux's places: home's usual directories as the desktop names them in `user-dirs.dirs` (XDG user directories, which
 * localised desktops rename: "Bureau", "Dokumente"), else their English names; the root file system, what is mounted
 * under `/media`, `/run/media` and `/mnt` as removable, and network file systems wherever mounted, with the desktop's own
 * network mounts (GVFS, under `/run/user/<id>/gvfs`). Plain files, read the same on the JVM and natively: no system call of its own.
 */
class LinuxPlaces(
    private val home: FilePath = home(),
    private val config: FilePath = setting("XDG_CONFIG_HOME")?.let(FilePath::of) ?: home.resolve(".config"),
    private val mounts: FilePath = FilePath.of("/proc/self/mounts"),
    private val runtime: FilePath? = setting("XDG_RUNTIME_DIR")?.let(FilePath::of),
) : SystemPlaces {
    override fun usual(): List<SystemPlace> {
        val named = userDirs()
        fun place(key: String, fallback: String, kind: SystemPlace.Kind): SystemPlace {
            val directory = named[key] ?: home.resolve(fallback)
            return SystemPlace(directory.name.ifEmpty { fallback }, directory, kind)
        }
        return SystemPlaces.existing(
            listOf(
                SystemPlace("Home", home, SystemPlace.Kind.HOME),
                place("DESKTOP", "Desktop", SystemPlace.Kind.DESKTOP),
                place("DOCUMENTS", "Documents", SystemPlace.Kind.DOCUMENTS),
                place("DOWNLOAD", "Downloads", SystemPlace.Kind.DOWNLOADS),
                place("PICTURES", "Pictures", SystemPlace.Kind.PICTURES),
                place("MUSIC", "Music", SystemPlace.Kind.MUSIC),
                place("VIDEOS", "Videos", SystemPlace.Kind.VIDEOS),
            ).filter { it.kind == SystemPlace.Kind.HOME || it.directory != home },
        )
    }

    /** `XDG_<KEY>_DIR="$HOME/<name>"` lines of `user-dirs.dirs`, by key; a directory set to home itself means none. */
    internal fun userDirs(): Map<String, FilePath> {
        return linesOf(config.resolve("user-dirs.dirs")).mapNotNull { line ->
            val match = USER_DIR.matchEntire(line.trim()) ?: return@mapNotNull null
            val (key, value) = match.destructured
            val path = if (value.startsWith("\$HOME")) home.resolve(value.removePrefix("\$HOME").trimStart('/')) else FilePath.of(value)
            (key to path).takeIf { path != home }
        }.toMap()
    }

    override fun volumes(): List<SystemPlace> {
        val listed = linesOf(mounts).mapNotNull { line ->
            val fields = line.split(' ')
            if (fields.size < 3) return@mapNotNull null
            val point = FilePath.of(unescape(fields[1]))
            val type = fields[2]
            when {
                type in NETWORK_FILE_SYSTEMS -> SystemPlace(point.name.ifEmpty { point.text }, point, SystemPlace.Kind.NETWORK)
                REMOVABLE_ROOTS.any { point.startsWith(it) && point != it } && !point.startsWith(FilePath.of("/run/user")) ->
                    SystemPlace(point.name, point, SystemPlace.Kind.REMOVABLE)
                else -> null
            }
        }
        // The desktop's own network mounts (a share opened in the file manager), each a directory of GVFS's.
        val gvfs = runtime?.resolve("gvfs")?.let { directory ->
            childrenOf(directory).map { SystemPlace(gvfsName(it.name), it, SystemPlace.Kind.NETWORK) }
        }.orEmpty()
        val root = SystemPlace("File system", FilePath.of("/"), SystemPlace.Kind.DRIVE)
        return listOf(root) + (listed + gvfs).sortedWith(compareBy({ it.kind }, { it.name.lowercase() })).distinctBy { it.directory }
    }

    private companion object {
        val USER_DIR = Regex("""XDG_([A-Z]+)_DIR="([^"]*)"""")
        val REMOVABLE_ROOTS = listOf("/media", "/run/media", "/mnt").map(FilePath::of)

        /** A mount point as `/proc/self/mounts` writes it: a space, tab, newline or backslash as an octal escape. */
        fun unescape(point: String): String = Regex("""\\([0-7]{3})""").replace(point) { it.groupValues[1].toInt(8).toChar().toString() }

        /** A GVFS mount's directory name (`smb-share:server=nas,share=games`) as a person reads it: `games on nas`. */
        fun gvfsName(directory: String): String {
            val fields = directory.substringAfter(':', "").split(',').mapNotNull { field -> field.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
            val host = fields["server"] ?: fields["host"]
            val share = fields["share"] ?: fields["prefix"]?.trim('/')
            return when {
                host != null && !share.isNullOrEmpty() -> "$share on $host"
                host != null -> host
                else -> directory
            }
        }
    }
}

/**
 * macOS's places: home's usual directories, which Finder keeps at fixed names, and the volumes under `/Volumes`, the start-up
 * disk first (the one that is `/`), network ones by their file systems' types (SMB, NFS, AFP, WebDAV, [fileSystemType]).
 */
object MacPlaces : SystemPlaces {
    private val home = home()

    override fun usual(): List<SystemPlace> = SystemPlaces.existing(
        listOf(
            SystemPlace("Home", home, SystemPlace.Kind.HOME),
            SystemPlace("Desktop", home.resolve("Desktop"), SystemPlace.Kind.DESKTOP),
            SystemPlace("Documents", home.resolve("Documents"), SystemPlace.Kind.DOCUMENTS),
            SystemPlace("Downloads", home.resolve("Downloads"), SystemPlace.Kind.DOWNLOADS),
            SystemPlace("Pictures", home.resolve("Pictures"), SystemPlace.Kind.PICTURES),
            SystemPlace("Music", home.resolve("Music"), SystemPlace.Kind.MUSIC),
            SystemPlace("Movies", home.resolve("Movies"), SystemPlace.Kind.VIDEOS),
        ),
    )

    override fun volumes(): List<SystemPlace> {
        val root = FilePath.of("/")
        val volumes = childrenOf(FilePath.of("/Volumes")).mapNotNull { volume ->
            val real = runCatching { Disk.realPath(volume) }.getOrNull() ?: return@mapNotNull null
            // The start-up disk shows in /Volumes as a link to /.
            if (real == root) return@mapNotNull SystemPlace(volume.name, root, SystemPlace.Kind.DRIVE)
            val type = fileSystemType(volume)
            SystemPlace(volume.name, volume, if (type in NETWORK_FILE_SYSTEMS) SystemPlace.Kind.NETWORK else SystemPlace.Kind.REMOVABLE)
        }
        val startUp = volumes.firstOrNull { it.directory == root } ?: SystemPlace("Macintosh HD", root, SystemPlace.Kind.DRIVE)
        return listOf(startUp) + volumes.filter { it.directory != root }.sortedBy { it.kind }
    }
}
