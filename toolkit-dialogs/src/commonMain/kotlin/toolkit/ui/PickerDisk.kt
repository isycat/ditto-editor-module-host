package toolkit.ui

import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.FileEntry
import com.isycat.compose.ditto.Usual
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.shown
import toolkit.files.shownSeparator
import toolkit.files.userHome
import toolkit.shell.SystemPlace
import toolkit.shell.SystemPlaces
import toolkit.text.loc
import kotlin.coroutines.CoroutineContext
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * The computer's files as the shared file picker reads them ([com.isycat.compose.ditto.Disk]), always on [io], never the
 * interface's thread. Its paths are written as the system writes them ([FilePath.shown]), as the person types and reads
 * them. Down its side stand home and its usual directories ([system]), the program's own [places], then the volumes.
 */
internal class PickerDisk(
    private val places: () -> List<FilePlace> = { emptyList() },
    private val system: SystemPlaces = SystemPlaces.current,
    /** The path a paste opens: a file copied in the file manager, or text naming one whole; null where the clipboard holds neither. */
    private val pasted: () -> FilePath? = { null },
    /** The icons of the program's own kinds of file, by extension, ahead of the picker's own. */
    private val kinds: Map<String, ImageVector> = emptyMap(),
    /** The directory it is kept within, called as the program calls it. */
    private val within: FilePlace? = null,
    private val io: CoroutineContext = Dispatchers.IO,
) : com.isycat.compose.ditto.Disk {
    private val root = within?.directory?.let(Disk::absolute)

    /** [work] off the interface's thread; what goes wrong says why in the person's words, put in a sentence by [saying]. */
    private suspend fun <T> reading(saying: (why: String) -> String = { it }, work: () -> T): T = try {
        withContext(io) { work() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (refused: Refused) {
        throw refused
    } catch (failure: Exception) {
        throw Refused(saying(why(failure)))
    }

    override suspend fun list(directory: String?): List<FileEntry> = reading {
        if (directory == null) Disk.roots().map { FileEntry(it.shown, driveName(it), directory = true, icon = Icons.Drive) }
        else Disk.browse(FilePath.of(directory)).map {
            val leads = Shortcuts.of(it)
            val directory = leads?.directory ?: it.isDirectory
            FileEntry(
                it.path.shown, if (leads == null) it.path.name else Shortcuts.shownName(it.path.name), directory,
                // A shortcut's own size says nothing of the file it leads to.
                it.size.takeIf { size -> size >= 0 && leads == null }, it.modified.takeIf { at -> at > 0 }, it.hidden,
                if (directory) null else iconOf(leads?.target?.name ?: it.path.name), leads?.target?.shown,
            )
        }
    }

    override suspend fun entry(path: String): FileEntry? = reading {
        val at = FilePath.of(path)
        Disk.kind(at)?.let { kind ->
            val leads = if (kind == FileKind.DIRECTORY) null else Shortcuts.of(at)
            if (leads == null) FileEntry(path, at.name, kind == FileKind.DIRECTORY)
            else FileEntry(path, Shortcuts.shownName(at.name), leads.directory, null, null, false, null, leads.target.shown)
        }
    }

    override suspend fun places(): List<com.isycat.compose.ditto.FilePlace> {
        val given = places.invoke().map { place(it.name, it.directory, it.icon, "Project".loc) }
        val (usual, volumes) = reading { system.usual() to system.volumes() }
        return usual.map { place(it.name, it.directory, iconOf(it.kind), "Places".loc, USUAL[it.kind]) } + given + volumes.map {
            place(it.name, it.directory, iconOf(it.kind), headingOf(it.kind))
        }
    }

    private fun place(name: String, directory: FilePath, icon: ImageVector, group: String, usual: Usual? = null) =
        com.isycat.compose.ditto.FilePlace(name, Disk.absolute(directory).shown, icon, group, usual)

    override suspend fun make(directory: String, name: String): String {
        val at = FilePath.of(directory)
        return reading({ "No directory can be made in {directory}: {why}".loc("directory" to at.name, "why" to it) }) { at.resolve(name).also(Disk::makeDirectories).shown }
    }

    override suspend fun rename(path: String, name: String): String {
        val from = FilePath.of(path)
        return reading({ "{name} can't be renamed: {why}".loc("name" to from.name, "why" to it) }) {
            // A shortcut's ending is not shown, so what is typed has none, and it keeps its own.
            val ending = if (Shortcuts.isNamed(from.name) && !Shortcuts.isNamed(name) && Shortcuts.of(from) != null) from.name.removePrefix(Shortcuts.shownName(from.name)) else ""
            val to = from.sibling(name + ending)
            when {
                to.text == from.text -> Unit
                Disk.stat(to) == null -> Disk.move(from, to)
                // A name changed only in its case names the same file where names ignore case (Windows, macOS), and
                // there a move to it does nothing: the file goes by a name of its own first.
                to.name.equals(from.name, ignoreCase = true) && Disk.sameFile(from, to) -> {
                    val aside = from.sibling(".${from.name}.${Random.nextLong().toULong().toString(36)}.renaming")
                    Disk.move(from, aside)
                    runCatching { Disk.move(aside, to) }.onFailure {
                        Disk.move(aside, from)
                        throw it
                    }
                }
                else -> throw Refused("{name} is already there".loc("name" to name))
            }
            to.shown
        }
    }

    override fun parent(path: String): String? = FilePath.of(path).parent?.shown

    override fun name(path: String): String {
        val at = FilePath.of(path)
        return if (at == root) within?.name.orEmpty().ifEmpty { at.name } else at.name.ifEmpty { driveName(at) }
    }

    override fun resolve(directory: String?, typed: String): String? {
        if (typed.isBlank()) return null
        val path = FilePath.of(typed)
        val at = directory?.let(FilePath::of) ?: return Disk.absolute(path).shown
        // On Windows `\Games` is on the drive that is open, whose root is more than the `/` it starts with.
        val whole = if (path.root == "/" && at.root.length > 1) FilePath.of(at.root + path.text.drop(1)) else at.resolve(path)
        return whole.takeIf { it.name.isNotEmpty() || it.names.isEmpty() && it.isAbsolute }?.shown
    }

    /** Why [name] can't name a file on any of the systems the toolkit runs on; null where it can. */
    override fun refuses(name: String): String? = when {
        name.isEmpty() -> "A name is needed".loc
        name == "." || name == ".." -> "{name} is no name".loc("name" to name)
        name.any { it in FORBIDDEN || it < ' ' } -> FORBIDDEN.filter { it in name }.ifEmpty { null }?.let { "A name can't hold {characters}".loc("characters" to it) } ?: "A name can't hold control characters".loc
        name.endsWith(' ') || name.endsWith('.') -> "A name can't end in a space or a full stop".loc
        name.substringBefore('.').uppercase() in RESERVED -> "{name} is a name Windows keeps for itself".loc("name" to name.substringBefore('.'))
        else -> null
    }

    override suspend fun copied(): String? = pasted()?.let { Disk.absolute(it).shown }

    /** `Today, 14:20`, or the day alone, `12 Dec 2026`. */
    @OptIn(ExperimentalTime::class)
    override fun written(modified: Long): String {
        val (day, time) = minuteOf(modified).split(' ')
        if (day == minuteOf(Clock.System.now().toEpochMilliseconds()).substringBefore(' ')) return "Today, {time}".loc("time" to time)
        val (year, month, date) = day.split('-')
        return "{day} {month} {year}".loc("day" to date.toInt(), "month" to dittoWords.months[month.toInt() - 1], "year" to year)
    }

    private fun iconOf(name: String): ImageVector {
        val extension = name.substringAfterLast('.', "").lowercase()
        kinds[extension]?.let { return it }
        return when (extension) {
            "png", "jpg", "jpeg", "tga", "exr", "hdr", "bmp", "ktx2", "dds", "webp" -> Icons.Texture
            "gltf", "glb", "fbx", "obj" -> Icons.Model
            "wav", "ogg", "mp3", "flac" -> Icons.Sound
            "kt", "kts", "java", "json", "jsonc", "toml", "yaml", "yml", "xml", "icls" -> Icons.Code
            "slang", "msl", "ksl", "hlsl", "glsl" -> Icons.Shader
            "env" -> Icons.Scene
            "ttf", "otf" -> Icons.Font
            else -> Icons.File
        }
    }

    /** Says why something could not be done, in the person's words. */
    private class Refused(why: String) : Exception(why)

    companion object {
        /** What no file name may hold on Windows, and so on none of the systems, so a project moves between them. */
        private const val FORBIDDEN = "<>:\"/\\|?*"
        private val RESERVED = setOf("CON", "PRN", "AUX", "NUL") + (1..9).flatMap { listOf("COM$it", "LPT$it") }

        /** The directories that have keys of their own. */
        private val USUAL = mapOf(
            SystemPlace.Kind.HOME to Usual.Home, SystemPlace.Kind.DESKTOP to Usual.Desktop,
            SystemPlace.Kind.DOCUMENTS to Usual.Documents, SystemPlace.Kind.DOWNLOADS to Usual.Downloads,
        )

        private fun headingOf(kind: SystemPlace.Kind): String = when (kind) {
            SystemPlace.Kind.REMOVABLE -> "Removable".loc
            SystemPlace.Kind.NETWORK -> "Network".loc
            else -> "Drives".loc
        }

        private fun iconOf(kind: SystemPlace.Kind): ImageVector = when (kind) {
            SystemPlace.Kind.HOME -> Icons.Home
            SystemPlace.Kind.DOCUMENTS -> Icons.File
            SystemPlace.Kind.DOWNLOADS -> Icons.Import
            SystemPlace.Kind.PICTURES -> Icons.Texture
            SystemPlace.Kind.MUSIC -> Icons.Music
            SystemPlace.Kind.VIDEOS -> Icons.Camera
            SystemPlace.Kind.DRIVE, SystemPlace.Kind.REMOVABLE -> Icons.Drive
            SystemPlace.Kind.NETWORK -> Icons.Link
            SystemPlace.Kind.DESKTOP -> Icons.Directory
        }

        /** [root] as its row and the path's first step name it: `C:`, or `/`. */
        private fun driveName(root: FilePath): String = root.shown.removeSuffix("\\").removeSuffix("/").ifEmpty { "/" }

        private fun why(failure: Throwable): String = when ((failure as? FileProblem)?.reason) {
            FileProblem.Reason.DENIED -> "access is denied".loc
            FileProblem.Reason.MISSING -> "it is no longer there".loc
            else -> (failure as? FileProblem)?.why ?: failure.message ?: failure::class.simpleName.orEmpty()
        }

        /** The directory files were last chosen from in this run, where a picker given nowhere to start begins. */
        @kotlin.concurrent.Volatile
        var last: FilePath? = null

        /**
         * Where a picker asked to start at [start] opens: there if a directory, its directory if a file, else where the last
         * one left off, or home. Kept within [root], where there is one, it opens at the root rather than outside it.
         * It looks at the disk, so is called off the interface's thread.
         */
        fun startDirectory(start: FilePath?, root: FilePath? = null): FilePath? {
            val inside = root?.let(Disk::absolute)
            return sequenceOf(start, start?.parent, last, inside ?: userHome()).filterNotNull().map(Disk::absolute)
                .filter { inside == null || it.startsWith(inside) }
                .firstOrNull { runCatching { Disk.kind(it) == FileKind.DIRECTORY }.getOrDefault(false) }
        }

        /**
         * [text] as a path given whole, as one pasted or dropped is: absolute (`C:\Games`, `/home/me`, `\\\\server\\share`)
         * or from home (`~/Games`); null for text that names no path, which is searched for as typed.
         */
        fun pathOf(text: String): FilePath? {
            val trimmed = text.trim().removeSurrounding("\"")
            if (trimmed.isEmpty() || '\n' in trimmed) return null
            val home = userHome()?.text.orEmpty()
            val path = FilePath.of(if (trimmed == "~" || trimmed.startsWith("~/") || trimmed.startsWith("~\\")) home + trimmed.substring(1) else trimmed)
            // On Windows a path is whole with its drive or share: one from `/` alone is on no drive yet.
            return path.takeIf { it.isAbsolute && (shownSeparator == "/" || it.root != "/") }
        }
    }
}
