package toolkit.ui

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import toolkit.text.loc

/** One row of a directory in the file picker: a directory or a file, its size in bytes and when it last changed, in ms. */
class FileEntry(val path: Path, val name: String, val dir: Boolean, val size: Long, val modified: Long, val hidden: Boolean = false)

/** What the file picker sorts a directory's rows by. Directories always come before files. */
enum class FileSort { NAME, MODIFIED, SIZE }

/**
 * What the file picker shows and has chosen, apart from how it draws ([FilePicker]): the directory open ([dir]; null for
 * the computer's drives), its rows read off the interface's thread ([load]), those that [query], the [patterns] and
 * [showHidden] let through in [sort] order ([shown]), which are selected, the row the keys move ([cursor]), and the
 * directories gone back and forward through. Files are chosen one at a time, or several where [multiple].
 */
class FileBrowser(
    /** The directory it opens at, as [startDirectory] finds it; null for the drives. */
    start: Path?,
    /** The patterns, such as `*.png`, files must match to show, unless [allFiles]; none for every file. */
    val patterns: List<String>,
    val multiple: Boolean,
    /**
     * The directory it is kept within, as the project's content or source is for what belongs to the project; null for the
     * whole computer. Nothing above it opens: not by Up, Back, a click or a typed path.
     */
    root: Path? = null,
    /** Whether only directories show, as when a directory is being chosen. */
    val directoriesOnly: Boolean = false,
) {
    val root: Path? = root?.toAbsolutePath()?.normalize()

    /** What [problem] says of [path], outside [root]. */
    private fun outside(path: Any): String =
        root?.let { "{path} is outside {directory}".loc("path" to path, "directory" to it.name) } ?: "{path} is outside this directory".loc("path" to path)

    /** Whether [path] is within [root], where there is one. */
    fun within(path: Path?): Boolean = root == null || (path != null && path.toAbsolutePath().normalize().startsWith(root))

    /** The directory open; null for the computer, its drives. */
    var dir: Path? by mutableStateOf(start?.toAbsolutePath()?.normalize())
        private set

    /** The open directory's rows as last read, in no order. */
    var entries: List<FileEntry> by mutableStateOf(emptyList())
        private set

    /** Whether the open directory is being read. */
    var loading by mutableStateOf(false)
        private set

    /** Why the open directory, or what was typed, could not be read; null where nothing went wrong. */
    var problem: String? by mutableStateOf(null)

    /** The name filter typed into the search box: rows whose names hold it, any case. */
    var query by mutableStateOf("")
        private set

    /** Filters the rows by [text] as it is typed, the first row left showing chosen, so Enter takes it. */
    fun search(text: String) {
        if (text == query) return
        query = text
        if (!text.isBlank() && shown.isNotEmpty()) click(0) else forget()
    }

    /** Whether every file shows, not only those matching [patterns]. */
    var allFiles by mutableStateOf(patterns.isEmpty())

    /** Whether hidden files and directories show. */
    var showHidden by mutableStateOf(false)

    var sort by mutableStateOf(FileSort.NAME)
        private set
    var descending by mutableStateOf(false)
        private set

    /** The rows shown, in order. */
    val shown: List<FileEntry> by derivedStateOf {
        val visible = entries.filter { entry ->
            (showHidden || !entry.hidden) &&
                (entry.dir || !directoriesOnly && (allFiles || matches(entry.name))) &&
                (query.isBlank() || entry.name.contains(query.trim(), ignoreCase = true))
        }
        val order = when (sort) {
            FileSort.NAME -> NaturalOrder.compareBy(FileEntry::name)
            FileSort.MODIFIED -> compareBy<FileEntry> { it.modified }.then(NaturalOrder.compareBy(FileEntry::name))
            FileSort.SIZE -> compareBy<FileEntry> { it.size }.then(NaturalOrder.compareBy(FileEntry::name))
        }
        val files = if (descending) order.reversed() else order
        // Directories have no size: sorted by size, they keep their names' order.
        val directories = if (sort == FileSort.SIZE) NaturalOrder.compareBy(FileEntry::name) else files
        visible.sortedWith { x, y ->
            when {
                x.dir != y.dir -> if (x.dir) -1 else 1
                x.dir -> directories.compare(x, y)
                else -> files.compare(x, y)
            }
        }
    }

    /** The rows selected, by path. */
    var selected: Set<Path> by mutableStateOf(emptySet())
        private set

    /**
     * The row the keys move from, and where a Shift-click or Shift-arrow selects from, by path: sorting, filtering or
     * reading the directory again moves rows, never which row they are.
     */
    private var cursorPath by mutableStateOf<Path?>(null)
    private var anchorPath: Path? = null

    /** The index in [shown] of the row the keys move from; -1 for none. */
    val cursor: Int by derivedStateOf { cursorPath?.let { at -> shown.indexOfFirst { it.path == at } } ?: -1 }

    private fun forget() {
        cursorPath = null
        anchorPath = null
        selected = emptySet()
    }

    private val back = androidx.compose.runtime.mutableStateListOf<Path?>()
    private val forward = androidx.compose.runtime.mutableStateListOf<Path?>()
    val canGoBack: Boolean get() = back.isNotEmpty()
    val canGoForward: Boolean get() = forward.isNotEmpty()
    val canGoUp: Boolean get() = dir != null && dir != root

    /** The files chosen, as the Open button takes them: the selected files, never directories. */
    val chosenFiles: List<Path>
        get() = shown.filter { !it.dir && it.path in selected }.map { it.path }

    /** Whether [name] matches one of [patterns], as `*.png` matches `Rock.PNG`. */
    fun matches(name: String): Boolean = patterns.isEmpty() || patterns.any { pattern ->
        pattern == "*" || pattern == "*.*" || if (pattern.startsWith("*")) name.endsWith(pattern.substring(1), ignoreCase = true) else name.equals(pattern, ignoreCase = true)
    }

    /** Opens [to] (null for the drives), remembering where it was for Back. */
    fun go(to: Path?) {
        val target = to?.toAbsolutePath()?.normalize()
        if (target == dir || !within(target)) return
        back.addLast(dir)
        forward.clear()
        show(target)
    }

    fun goBack() {
        val to = back.removeLastOrNull() ?: return
        forward.addLast(dir)
        show(to)
    }

    fun goForward() {
        val to = forward.removeLastOrNull() ?: return
        back.addLast(dir)
        show(to)
    }

    /** Opens the directory holding the open one, the cursor on where it came from. */
    fun goUp() {
        val from = dir ?: return
        if (!canGoUp) return
        go(from.parent)
        cameFrom = from
    }

    /** The directory just left by going up, which the cursor lands on once its parent is read. */
    private var cameFrom: Path? = null

    private fun show(to: Path?) {
        dir = to
        entries = emptyList()
        forget()
        query = ""
        problem = null
        cameFrom = null
    }

    /**
     * Reads the open directory's rows on [io], never the interface's thread: a directory of thousands of files, or one on a
     * slow drive, never holds a frame. A move to another directory while it reads cancels it, as the caller's effect does.
     */
    suspend fun load(io: kotlin.coroutines.CoroutineContext = Dispatchers.IO) {
        val reading = dir
        loading = true
        val read = withContext(io) { runCatching { if (reading == null) drives() else list(reading) } }
        loading = false
        if (reading != dir) return
        read.onSuccess { rows ->
            entries = rows
            problem = null
            // The directory come up from, or the row asked to be shown ([reveal]), is chosen as the directory shows.
            val back = revealing ?: cameFrom
            revealing = null
            val at = if (back != null) shown.indexOfFirst { it.path == back } else -1
            if (at >= 0) click(at)
        }.onFailure { failure ->
            entries = emptyList()
            problem = reading?.let { "{directory} can't be read: {why}".loc("directory" to it, "why" to why(failure)) } ?: "The drives can't be read: {why}".loc("why" to why(failure))
        }
    }

    /** The row chosen as the directory next read shows: a file dropped or renamed, or a directory made. */
    private var revealing: Path? = null

    /**
     * Shows [path]: a directory opens, a file's directory opens with the file chosen in it. As a directory or file dropped from the
     * file manager is shown. Returns the file, or null for a directory; nothing outside [root] opens.
     */
    suspend fun reveal(path: Path, io: kotlin.coroutines.CoroutineContext = Dispatchers.IO): Path? {
        val target = path.toAbsolutePath().normalize()
        if (!within(target)) {
            problem = outside(target)
            return null
        }
        val directory = withContext(io) { runCatching { target.isDirectory() }.getOrDefault(false) }
        if (directory) {
            go(target)
            return null
        }
        val parent = target.parent ?: return null
        if (parent == dir) {
            refresh(io)
            shown.indexOfFirst { it.path == target }.takeIf { it >= 0 }?.let { click(it) }
        } else {
            go(parent)
            revealing = target
        }
        return target
    }

    /**
     * Renames [path] to [name] in its directory, as F2 does: the row renamed stays chosen. Returns why it could not be,
     * or null once done.
     */
    suspend fun rename(path: Path, name: String, io: kotlin.coroutines.CoroutineContext = Dispatchers.IO): String? {
        val trimmed = name.trim()
        if (trimmed == path.name) return null
        nameProblem(trimmed)?.let { return it }
        val target = path.resolveSibling(trimmed)
        val failure = withContext(io) {
            runCatching {
                // A name changed only in its case names the same file where names ignore case (Windows, macOS), and there
                // a move to it does nothing: the file goes by a name of its own first.
                if (Files.exists(target, LinkOption.NOFOLLOW_LINKS) && Files.isSameFile(path, target)) {
                    val aside = path.resolveSibling(".${path.name}.${System.nanoTime()}.renaming")
                    Files.move(path, aside)
                    Files.move(aside, target)
                } else {
                    Files.move(path, target)
                }
            }.exceptionOrNull()
        }
        if (failure != null) {
            return if (failure is java.nio.file.FileAlreadyExistsException) "{name} is already there".loc("name" to trimmed) else "{name} can't be renamed: {why}".loc("name" to path.name, "why" to why(failure))
        }
        refresh(io)
        shown.indexOfFirst { it.path == target }.takeIf { it >= 0 }?.let { click(it) }
        return null
    }

    /**
     * Makes a directory in the open one, named "New directory" or the first of "New directory 2", "New directory 3"... free, and
     * chooses it, as Ctrl+Shift+N does; null where it could not be made ([problem] says why).
     */
    suspend fun newDirectory(io: kotlin.coroutines.CoroutineContext = Dispatchers.IO): Path? {
        val at = dir ?: return null
        val made = withContext(io) {
            runCatching {
                generateSequence(1) { it + 1 }.map { if (it == 1) "New directory".loc else "New directory {number}".loc("number" to it) }
                    .map(at::resolve).first { !Files.exists(it, LinkOption.NOFOLLOW_LINKS) }
                    .let(Files::createDirectory)
            }
        }
        return made.fold({ path ->
            refresh(io)
            shown.indexOfFirst { it.path == path }.takeIf { it >= 0 }?.let { click(it) }
            path
        }, { failure ->
            problem = "No directory can be made in {directory}: {why}".loc("directory" to at.name, "why" to why(failure))
            null
        })
    }

    /**
     * Where a file named [typed] is saved: in the open directory, or where a path typed whole says, with the first pattern's
     * extension added where its name matches none of [patterns] and only those show; null where it can't be (why in
     * [problem]). A directory typed is opened instead, as the system's dialogs do, and null returned.
     */
    suspend fun saveTarget(typed: String, io: kotlin.coroutines.CoroutineContext = Dispatchers.IO): Path? {
        val trimmed = typed.trim().removeSurrounding("\"")
        if (trimmed.isEmpty()) return null
        val path = runCatching { (dir?.resolve(trimmed) ?: Path.of(trimmed)).toAbsolutePath().normalize() }.getOrNull()
        if (path == null || path.fileName == null) {
            // Windows' paths refuse a name's forbidden characters before nameProblem sees them: say which they are.
            problem = nameProblem(trimmed.substringAfterLast('/').substringAfterLast('\\')) ?: "{name} is no file name".loc("name" to trimmed)
            return null
        }
        if (!within(path)) {
            problem = outside(path)
            return null
        }
        if (withContext(io) { runCatching { path.isDirectory() }.getOrDefault(false) }) {
            go(path)
            return null
        }
        nameProblem(path.name)?.let {
            problem = it
            return null
        }
        val extension = patterns.firstOrNull()?.takeIf { it.startsWith("*.") }?.substring(1)
        val named = if (extension != null && !allFiles && !matches(path.name)) path.resolveSibling(path.name + extension) else path
        val parent = named.parent
        if (parent == null || !withContext(io) { runCatching { parent.isDirectory() }.getOrDefault(false) }) {
            problem = "There is no directory {directory} to save into".loc("directory" to (parent ?: named))
            return null
        }
        return named
    }

    /** Reads the open directory again, keeping what is selected that is still there. */
    suspend fun refresh(io: kotlin.coroutines.CoroutineContext = Dispatchers.IO) {
        val keep = selected
        val at = dir
        val read = withContext(io) { runCatching { if (at == null) drives() else list(at) } }
        if (at != dir) return
        read.onSuccess { rows ->
            entries = rows
            val there = rows.mapTo(HashSet()) { it.path }
            selected = keep.filterTo(HashSet()) { it in there }
            if (cursorPath !in there) cursorPath = null
            if (anchorPath !in there) anchorPath = null
        }
    }

    fun sortBy(by: FileSort) {
        if (sort == by) descending = !descending else {
            sort = by
            descending = by != FileSort.NAME
        }
    }

    /** A click on the row at [index]: selects it alone, or with Ctrl adds or takes it away, or with Shift selects the run from the anchor. */
    fun click(index: Int, ctrl: Boolean = false, shift: Boolean = false) {
        val rows = shown
        if (index !in rows.indices) return
        val row = rows[index]
        val anchor = anchorPath?.let { at -> rows.indexOfFirst { it.path == at } } ?: -1
        selected = when {
            multiple && shift && anchor >= 0 -> rows.subList(minOf(anchor, index), maxOf(anchor, index) + 1).mapTo(HashSet()) { it.path }
            // A Path is an Iterable of its names: minusElement and plusElement take it whole.
            multiple && ctrl -> if (row.path in selected) selected.minusElement(row.path) else selected.plusElement(row.path)
            else -> setOf(row.path)
        }
        if (!(multiple && shift && anchor >= 0)) anchorPath = row.path
        cursorPath = row.path
    }

    /** Moves the cursor [by] rows, selecting where it lands, or the run to it with [extend]. */
    fun move(by: Int, extend: Boolean = false) {
        val rows = shown
        if (rows.isEmpty()) return
        val cursor = cursor
        val to = if (cursor < 0) (if (by > 0) 0 else rows.size - 1) else (cursor + by).coerceIn(0, rows.size - 1)
        click(to, shift = extend)
    }

    /** Selects every file shown, where several can be chosen. */
    fun selectAll() {
        if (!multiple) return
        selected = shown.filter { !it.dir }.mapTo(HashSet()) { it.path }
    }

    /**
     * Opening the row at [index], as a double-click or Enter does: a directory opens in the picker; a file is chosen, with
     * the rest selected where several can be. Returns the files chosen, or null where a directory opened or nothing was.
     */
    fun activate(index: Int): List<Path>? {
        val row = shown.getOrNull(index) ?: return null
        if (row.dir) {
            go(row.path)
            return null
        }
        if (row.path !in selected) click(index)
        return chosenFiles.takeIf { it.isNotEmpty() }
    }

    /**
     * What the person typed into the address bar: a directory opens; a file that can be chosen is chosen and returned;
     * anything else says why not ([problem]).
     */
    suspend fun typed(text: String, io: kotlin.coroutines.CoroutineContext = Dispatchers.IO): List<Path>? {
        val trimmed = text.trim().removeSurrounding("\"")
        if (trimmed.isEmpty()) return null
        val path = runCatching { (dir?.resolve(trimmed) ?: Path.of(trimmed)).toAbsolutePath().normalize() }.getOrNull()
        if (path == null) {
            problem = "{path} is no path".loc("path" to trimmed)
            return null
        }
        if (!within(path)) {
            problem = outside(path)
            return null
        }
        // A path on a slow or sleeping drive takes a while to look at: never on the interface's thread.
        val (directory, file) = withContext(io) { runCatching { path.isDirectory() to path.isRegularFile() }.getOrDefault(false to false) }
        when {
            directory -> go(path)
            file -> return listOf(path)
            else -> problem = "There is no directory or file at {path}".loc("path" to path)
        }
        return null
    }

    companion object {
        /** The directory files were last chosen from in this run, where a picker given nowhere to start begins. */
        @Volatile
        var lastDirectory: Path? = null

        /**
         * Where a picker asked to start at [start] opens: there if a directory, its directory if a file, else where the last
         * one left off, or home. Kept within [root], where there is one, it opens at the root rather than outside it.
         * It looks at the disk, so is called off the interface's thread.
         */
        fun startDirectory(start: Path?, root: Path? = null): Path? {
            val inside = root?.toAbsolutePath()?.normalize()
            val candidates = sequence {
                if (start != null) {
                    yield(start)
                    yield(start.parent)
                }
                yield(lastDirectory)
                yield(inside ?: Path.of(System.getProperty("user.home")))
            }
            return candidates.filterNotNull().map { it.toAbsolutePath().normalize() }
                .filter { inside == null || it.startsWith(inside) }
                .firstOrNull { runCatching { it.isDirectory() }.getOrDefault(false) }
        }

        /** The directories in [dir], hidden ones left out, in natural order; none where it can't be read. */
        fun directories(dir: Path): List<Path> = runCatching {
            list(dir).filter { it.dir && !it.hidden }.sortedWith(NaturalOrder.compareBy(FileEntry::name)).map { it.path }
        }.getOrDefault(emptyList())

        /** The rows of [dir], unsorted. Rows whose attributes can't be read still show, as unknown size and date. */
        fun list(dir: Path): List<FileEntry> = Files.newDirectoryStream(dir).use { stream ->
            stream.map { path ->
                val attributes = runCatching { Files.readAttributes(path, BasicFileAttributes::class.java) }.getOrNull()
                    ?: runCatching { Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS) }.getOrNull()
                FileEntry(
                    path, path.name, attributes?.isDirectory ?: false,
                    if (attributes?.isDirectory == false) attributes.size() else -1L,
                    attributes?.lastModifiedTime()?.toMillis() ?: 0L,
                    path.name.startsWith(".") || runCatching { Files.isHidden(path) }.getOrDefault(false),
                )
            }
        }

        /** The computer's drives, as its roots, such as `C:\` and `D:\`. */
        fun drives(): List<FileEntry> = java.nio.file.FileSystems.getDefault().rootDirectories.map { root ->
            FileEntry(root, root.toString().removeSuffix("\\").removeSuffix("/").ifEmpty { "/" }, true, -1L, 0L)
        }

        /** Why [name] can't name a file on any of the systems the toolkit runs on; null where it can. */
        fun nameProblem(name: String): String? = when {
            name.isEmpty() -> "A name is needed".loc
            name == "." || name == ".." -> "{name} is no name".loc("name" to name)
            name.any { it in FORBIDDEN || it < ' ' } -> FORBIDDEN.filter { it in name }.ifEmpty { null }?.let { "A name can't hold {characters}".loc("characters" to it) } ?: "A name can't hold control characters".loc
            name.endsWith(' ') || name.endsWith('.') -> "A name can't end in a space or a full stop".loc
            name.substringBefore('.').uppercase() in RESERVED -> "{name} is a name Windows keeps for itself".loc("name" to name.substringBefore('.'))
            else -> null
        }

        /** What no file name may hold on Windows, and so on none of the systems, so a project moves between them. */
        private const val FORBIDDEN = "<>:\"/\\|?*"
        private val RESERVED = setOf("CON", "PRN", "AUX", "NUL") + (1..9).flatMap { listOf("COM$it", "LPT$it") }

        private fun why(failure: Throwable): String = when (failure) {
            is java.nio.file.AccessDeniedException -> "access is denied".loc
            is java.nio.file.NoSuchFileException -> "it is no longer there".loc
            is java.nio.file.FileSystemException -> failure.reason ?: failure::class.simpleName.orEmpty()
            else -> failure.message ?: failure::class.simpleName.orEmpty()
        }
    }
}

/** Names in the order people expect: any case, and numbers by value, so `plant 2` comes before `plant 10`. */
object NaturalOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val x = a[i]
            val y = b[j]
            if (x.isDigit() && y.isDigit()) {
                val endA = digitsEnd(a, i)
                val endB = digitsEnd(b, j)
                val numberA = a.substring(i, endA).trimStart('0')
                val numberB = b.substring(j, endB).trimStart('0')
                if (numberA.length != numberB.length) return numberA.length - numberB.length
                val byValue = numberA.compareTo(numberB)
                if (byValue != 0) return byValue
                i = endA
                j = endB
            } else {
                val byLetter = x.lowercaseChar().compareTo(y.lowercaseChar())
                if (byLetter != 0) return byLetter
                i++
                j++
            }
        }
        val byLength = (a.length - i) - (b.length - j)
        return if (byLength != 0) byLength else a.compareTo(b)
    }

    private fun digitsEnd(text: String, from: Int): Int {
        var end = from
        while (end < text.length && text[end].isDigit()) end++
        return end
    }

    /** Orders by the name [of] gives each. */
    fun <T> compareBy(of: (T) -> String): Comparator<T> = Comparator { a, b -> compare(of(a), of(b)) }
}
