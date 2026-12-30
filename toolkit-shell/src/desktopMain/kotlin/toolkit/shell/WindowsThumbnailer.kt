package toolkit.shell

import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.userHome

/**
 * The library Explorer draws the files' previews with (`toolkit-thumbnailer.dll`, thumbnailer_win.c) and the directory it
 * shares with every program of the person's that saves previews ([ThumbnailCache] on the JVM): `.ditto` in their home, the
 * library in `shell`, the previews in `thumbnails`. The library has the same directory compiled in. Never the system's
 * application data directories, where hosts up to 0.64.0 kept both ([leaveAppData] moves them out).
 *
 * Programs with different versions of the host share it, so a program puts its library there only where it is not older
 * than the one that is there ([install]).
 */
object WindowsThumbnailer {
    /** The library's file name, here and in the host's jar. */
    const val FILE: String = "toolkit-thumbnailer.dll"

    /** The library's class, as Windows knows it. */
    const val CLSID: String = "{D1770A01-7468-4D62-9A50-697379636174}"

    /** The key under the person's classes whose default value says where the library is. */
    const val KEY: String = "CLSID\\$CLSID\\InprocServer32"

    /** The directory every program shares, in the person's [home]. */
    fun directory(home: FilePath = checkNotNull(userHome()) { "no home directory" }): FilePath = home.resolve(".ditto")

    /**
     * Puts the library [dll] in the shared [directory], and says where the library is that Windows is to load: a newer one
     * that is there already stays, and so does the one Windows has [registered] (the [KEY]'s value) where another program
     * keeps it in a directory of its own, no older than this. Null where it could not be written and none is there.
     */
    fun install(dll: ByteArray, registered: String? = null, directory: FilePath = directory()): FilePath? {
        val place = directory.resolve("shell/$FILE")
        registered?.let { standing(it, dll) }?.takeIf { it != place }?.let { return it }
        val there = runCatching { Disk.read(place) }.getOrNull()
        if (there == null || !there.contentEquals(dll) && version(there) <= version(dll)) runCatching { replace(place, dll) }
        return place.takeIf { Disk.kind(it) == FileKind.FILE }
    }

    /** Where Windows has the library [registered], if that one is there, not in the application data directories and no older than [dll]; else null. */
    internal fun standing(registered: String, dll: ByteArray): FilePath? {
        val path = pathOf(registered)
        if (isInAppData(path)) return null
        val its = runCatching { Disk.read(path) }.getOrNull() ?: return null
        return path.takeIf { version(its) >= version(dll) }
    }

    /**
     * Takes what earlier hosts put in [local], the system's directory for application data, out of it: where Windows still
     * has the library [registered] there, this program's [dll] is installed in the shared [directory] and [register]ed, then
     * the old library and previews are removed. Only files the host itself names so are, and the directories that leaves
     * empty; what a program keeps beside them stays. Nothing changes while the library there is the registered one and this program carries none.
     * The old library stays while Explorer has it loaded; a later start removes it. True where something else was registered.
     */
    fun leaveAppData(
        local: FilePath,
        registered: String?,
        dll: ByteArray?,
        directory: FilePath = directory(),
        register: (String) -> Unit,
    ): Boolean {
        val old = local.resolve("ditto")
        val moves = registered != null && pathOf(registered).startsWith(old)
        if (moves) register(windowsText(install(dll ?: return false, directory = directory) ?: return false))
        // A directory is looked into only where it is one itself, not a link to a place elsewhere.
        fun own(path: FilePath) = Disk.stat(path)?.kind == FileKind.DIRECTORY
        if (!own(old)) return moves
        val shell = old.resolve("shell")
        val previews = old.resolve("thumbnails")
        if (own(shell)) runCatching { Disk.delete(shell.resolve(FILE)) }
        if (own(previews)) {
            for (file in runCatching { Disk.list(previews) }.getOrDefault(emptyList())) {
                if (file.kind == FileKind.FILE && PREVIEW.matches(file.path.name)) runCatching { Disk.delete(file.path) }
            }
        }
        // A directory that still has something in it is not deleted.
        for (directory in listOf(shell, previews, old)) if (own(directory)) runCatching { Disk.delete(directory) }
        return moves
    }

    /** [path] as the registry has paths. */
    fun windowsText(path: FilePath): String = path.text.replace('/', '\\')

    /** The version thumbnailer_win.c gives itself (VERSION); 1 for those from before it did. */
    internal fun version(dll: ByteArray): Int {
        val at = (0..dll.size - MARK.size).firstOrNull { start -> MARK.indices.all { dll[start + it] == MARK[it] } } ?: return 1
        var version = 0
        var next = at + MARK.size
        while (next < dll.size && dll[next] in '0'.code.toByte()..'9'.code.toByte()) version = version * 10 + (dll[next++] - '0'.code.toByte())
        return version
    }

    private fun isInAppData(path: FilePath) = path.names.any { it.equals("AppData", ignoreCase = true) }

    private fun pathOf(registered: String) = FilePath.of(registered.trim().trim('"'))

    /** Writes [dll] to [place]. Windows replaces no library a program has loaded but renames it, so that one goes aside, until a later start can remove it. */
    private fun replace(place: FilePath, dll: ByteArray) {
        val shell = checkNotNull(place.parent)
        fun asides() = runCatching { Disk.list(shell) }.getOrDefault(emptyList()).map { it.path }.filter { it.name.startsWith(ASIDE) }
        for (aside in asides()) runCatching { Disk.delete(aside) }
        if (runCatching { Disk.write(place, dll) }.isSuccess) return
        val taken = asides().mapTo(HashSet()) { it.name }
        val aside = shell.resolve(generateSequence(1) { it + 1 }.map { "$ASIDE$it" }.first { it !in taken })
        Disk.move(place, aside)
        try {
            Disk.write(place, dll)
        } catch (failed: Exception) {
            if (Disk.kind(place) == null) Disk.move(aside, place)
            throw failed
        }
        runCatching { Disk.delete(aside) }
    }

    private const val ASIDE = "$FILE.old"
    private val MARK = "toolkit-thumbnailer version ".encodeToByteArray()

    /** A preview, or one half written, as [ThumbnailCache] and the library name them. */
    internal val PREVIEW = Regex("[0-9a-f]{64}\\.png(\\.\\d+\\.tmp\\.png)?|thumb-.*\\.tmp")
}
