package toolkit.shell

import java.nio.file.Files
import java.nio.file.Path

/** A directory a file picker lists down its side: one of home's usual directories, or a volume, as the system names it. */
class SystemPlace(val name: String, val directory: Path, val kind: Kind) {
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
        val current: SystemPlaces by lazy {
            val os = System.getProperty("os.name").orEmpty()
            when {
                os.startsWith("Windows") -> WindowsPlaces
                os.startsWith("Mac") -> MacPlaces
                else -> LinuxPlaces()
            }
        }

        /** The directories of [candidates] that are there, each once. */
        internal fun existing(candidates: List<SystemPlace>): List<SystemPlace> =
            candidates.filter { runCatching { Files.isDirectory(it.directory) }.getOrDefault(false) }.distinctBy { it.directory }
    }
}

/** File systems reached over a network, as Linux and macOS name their mounts' types. */
internal val NETWORK_FILE_SYSTEMS = setOf(
    "cifs", "smb", "smb2", "smb3", "smbfs", "nfs", "nfs4", "afpfs", "webdav", "davfs", "fuse.sshfs", "sshfs", "fuse.rclone", "9p",
)

/**
 * Linux's places: home's usual directories as the desktop names them in `user-dirs.dirs` (XDG user directories, which
 * localised desktops rename: "Bureau", "Dokumente"), else their English names; the root file system, what is mounted
 * under `/media`, `/run/media` and `/mnt` as removable, and network file systems wherever mounted, with the desktop's own
 * network mounts (GVFS, under `/run/user/<id>/gvfs`). Plain files and Java's own file stores: no system call of its own.
 */
class LinuxPlaces(
    private val home: Path = Path.of(System.getProperty("user.home")),
    private val config: Path = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }?.let(Path::of) ?: home.resolve(".config"),
    private val mounts: Path = Path.of("/proc/self/mounts"),
    private val runtime: Path? = System.getenv("XDG_RUNTIME_DIR")?.takeIf { it.isNotBlank() }?.let(Path::of),
) : SystemPlaces {
    override fun usual(): List<SystemPlace> {
        val named = userDirs()
        fun place(key: String, fallback: String, kind: SystemPlace.Kind): SystemPlace {
            val directory = named[key] ?: home.resolve(fallback)
            return SystemPlace(directory.fileName?.toString() ?: fallback, directory, kind)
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
    internal fun userDirs(): Map<String, Path> {
        val file = config.resolve("user-dirs.dirs")
        val lines = runCatching { Files.readAllLines(file) }.getOrDefault(emptyList())
        return lines.mapNotNull { line ->
            val match = USER_DIR.matchEntire(line.trim()) ?: return@mapNotNull null
            val (key, value) = match.destructured
            val path = if (value.startsWith("\$HOME")) home.resolve(value.removePrefix("\$HOME").trimStart('/')) else Path.of(value)
            (key to path.normalize()).takeIf { path.normalize() != home.normalize() }
        }.toMap()
    }

    override fun volumes(): List<SystemPlace> {
        val listed = runCatching { Files.readAllLines(mounts) }.getOrDefault(emptyList()).mapNotNull { line ->
            val fields = line.split(' ')
            if (fields.size < 3) return@mapNotNull null
            val point = Path.of(unescape(fields[1]))
            val type = fields[2]
            when {
                type in NETWORK_FILE_SYSTEMS -> SystemPlace(point.fileName?.toString() ?: point.toString(), point, SystemPlace.Kind.NETWORK)
                REMOVABLE_ROOTS.any { point.startsWith(it) && point != it } && !point.startsWith("/run/user") ->
                    SystemPlace(point.fileName.toString(), point, SystemPlace.Kind.REMOVABLE)
                else -> null
            }
        }
        // The desktop's own network mounts (a share opened in the file manager), each a directory of GVFS's.
        val gvfs = runtime?.resolve("gvfs")?.let { directory ->
            runCatching { Files.list(directory).use { list -> list.toList() } }.getOrDefault(emptyList()).sorted().map {
                SystemPlace(gvfsName(it.fileName.toString()), it, SystemPlace.Kind.NETWORK)
            }
        }.orEmpty()
        val root = SystemPlace("File system", Path.of("/"), SystemPlace.Kind.DRIVE)
        return listOf(root) + (listed + gvfs).sortedWith(compareBy({ it.kind }, { it.name.lowercase() })).distinctBy { it.directory }
    }

    private companion object {
        val USER_DIR = Regex("""XDG_([A-Z]+)_DIR="([^"]*)"""")
        val REMOVABLE_ROOTS = listOf(Path.of("/media"), Path.of("/run/media"), Path.of("/mnt"))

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
 * disk first (the one that is `/`), network ones by their file systems' types (SMB, NFS, AFP, WebDAV). Plain Java: no
 * call into the system.
 */
object MacPlaces : SystemPlaces {
    private val home = Path.of(System.getProperty("user.home"))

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
        val root = Path.of("/")
        val volumes = runCatching { Files.list(Path.of("/Volumes")).use { it.toList() } }.getOrDefault(emptyList()).sorted().mapNotNull { volume ->
            val real = runCatching { volume.toRealPath() }.getOrNull() ?: return@mapNotNull null
            // The start-up disk shows in /Volumes as a link to /.
            if (real == root) return@mapNotNull SystemPlace(volume.fileName.toString(), root, SystemPlace.Kind.DRIVE)
            val type = runCatching { Files.getFileStore(volume).type() }.getOrDefault("")
            SystemPlace(volume.fileName.toString(), volume, if (type in NETWORK_FILE_SYSTEMS) SystemPlace.Kind.NETWORK else SystemPlace.Kind.REMOVABLE)
        }
        val startUp = volumes.firstOrNull { it.directory == root } ?: SystemPlace("Macintosh HD", root, SystemPlace.Kind.DRIVE)
        return listOf(startUp) + volumes.filter { it.directory != root }.sortedBy { it.kind }
    }
}
