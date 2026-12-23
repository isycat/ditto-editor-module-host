package toolkit.ui

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import toolkit.files.Disk
import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.shown
import toolkit.files.userHome
import toolkit.text.loc
import kotlin.concurrent.Volatile
import kotlin.random.Random

/** One row of a directory in the file picker: a directory or a file, its size in bytes and when it last changed, in ms. */
class FileEntry(val path: FilePath, val name: String, val dir: Boolean, val size: Long, val modified: Long, val hidden: Boolean = false)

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
    start: FilePath?,
    /** The patterns, such as `*.png`, files must match to show, unless [allFiles]; none for every file. */
    val patterns: List<String>,
    val multiple: Boolean,
    /**
     * The directory it is kept within, as the project's content or source is for what belongs to the project; null for the
     * whole computer. Nothing above it opens: not by Up, Back, a click or a typed path.
     */
    root: FilePath? = null,
    /** Whether only directories show, as when a directory is being chosen. */
    val directoriesOnly: Boolean = false,
) {
    val root: FilePath? = root?.let(Disk::absolute)

    /** What [problem] says of [path], outside [root]. */
    private fun outside(path: FilePath): String =
        root?.let { "{path} is outside {directory}".loc("path" to path.shown, "directory" to it.name) } ?: "{path} is outside this directory".loc("path" to path.shown)

    /** Whether [path] is within [root], where there is one. */
    fun within(path: FilePath?): Boolean = root == null || (path != null && Disk.absolute(path).startsWith(root))

    /** The directory open; null for the computer, its drives. */
    var dir: FilePath? by mutableStateOf(start?.let(Disk::absolute))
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
    var selected: Set<FilePath> by mutableStateOf(emptySet())
        private set

    /**
     * The row the keys move from, and where a Shift-click or Shift-arrow selects from, by path: sorting, filtering or
     * reading the directory again moves rows, never which row they are.
     */
    private var cursorPath by mutableStateOf<FilePath?>(null)
    private var anchorPath: FilePath? = null

    /** The index in [shown] of the row the keys move from; -1 for none. */
    val cursor: Int by derivedStateOf { cursorPath?.let { at -> shown.indexOfFirst { it.path == at } } ?: -1 }

    private fun forget() {
        cursorPath = null
        anchorPath = null
        selected = emptySet()
    }

    private val back = androidx.compose.runtime.mutableStateListOf<FilePath?>()
    private val forward = androidx.compose.runtime.mutableStateListOf<FilePath?>()
    val canGoBack: Boolean get() = back.isNotEmpty()
    val canGoForward: Boolean get() = forward.isNotEmpty()
    val canGoUp: Boolean get() = dir != null && dir != root

    /** The files chosen, as the Open button takes them: the selected files, never directories. */
    val chosenFiles: List<FilePath>
        get() = shown.filter { !it.dir && it.path in selected }.map { it.path }

    /** Whether [name] matches one of [patterns], as `*.png` matches `Rock.PNG`. */
    fun matches(name: String): Boolean = patterns.isEmpty() || patterns.any { pattern ->
        pattern == "*" || pattern == "*.*" || if (pattern.startsWith("*")) name.endsWith(pattern.substring(1), ignoreCase = true) else name.equals(pattern, ignoreCase = true)
    }

    /** Opens [to] (null for the drives), remembering where it was for Back. */
    fun go(to: FilePath?) {
        val target = to?.let(Disk::absolute)
        if (target == dir || !within(target)) return
        back.add(dir)
        forward.clear()
        show(target)
    }

    fun goBack() {
        val to = back.removeLastOrNull() ?: return
        forward.add(dir)
        show(to)
    }

    fun goForward() {
        val to = forward.removeLastOrNull() ?: return
        back.add(dir)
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
    private var cameFrom: FilePath? = null

    private fun show(to: FilePath?) {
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
            problem = reading?.let { "{directory} can't be read: {why}".loc("directory" to it.shown, "why" to why(failure)) } ?: "The drives can't be read: {why}".loc("why" to why(failure))
        }
    }

    /** The row chosen as the directory next read shows: a file dropped or renamed, or a directory made. */
    private var revealing: FilePath? = null

    /**
     * Shows [path]: a directory opens, a file's directory opens with the file chosen in it. As a directory or file dropped from the
     * file manager is shown. Returns the file, or null for a directory; nothing outside [root] opens.
     */
    suspend fun reveal(path: FilePath, io: kotlin.coroutines.CoroutineContext = Dispatchers.IO): FilePath? {
        val target = Disk.absolute(path)
        if (!within(target)) {
            problem = outside(target)
            return null
        }
        val directory = withContext(io) { isDirectory(target) }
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
    suspend fun rename(path: FilePath, name: String, io: kotlin.coroutines.CoroutineContext = Dispatchers.IO): String? {
        val trimmed = name.trim()
        if (trimmed == path.name) return null
        nameProblem(trimmed)?.let { return it }
        val target = path.sibling(trimmed)
        val taken = "{name} is already there".loc("name" to trimmed)
        val refused = withContext(io) {
            runCatching {
                when {
                    Disk.stat(target) == null -> Disk.move(path, target)
                    // A name changed only in its case names the same file where names ignore case (Windows, macOS), and
                    // there a move to it does nothing: the file goes by a name of its own first.
                    trimmed.equals(path.name, ignoreCase = true) && Disk.sameFile(path, target) -> {
                        val aside = path.sibling(".${path.name}.${Random.nextLong().toULong().toString(36)}.renaming")
                        Disk.move(path, aside)
                        runCatching { Disk.move(aside, target) }.onFailure {
                            Disk.move(aside, path)
                            throw it
                        }
                    }
                    else -> return@runCatching taken
                }
                null
            }.getOrElse { "{name} can't be renamed: {why}".loc("name" to path.name, "why" to why(it)) }
        }
        if (refused != null) return refused
        refresh(io)
        shown.indexOfFirst { it.path == target }.takeIf { it >= 0 }?.let { click(it) }
        return null
    }

    /**
     * Makes a directory in the open one, named "New directory" or the first of "New directory 2", "New directory 3"... free, and
     * chooses it, as Ctrl+Shift+N does; null where it could not be made ([problem] says why).
     */
    suspend fun newDirectory(io: kotlin.coroutines.CoroutineContext = Dispatchers.IO): FilePath? {
        val at = dir ?: return null
        val made = withContext(io) {
            runCatching {
                generateSequence(1) { it + 1 }.map { if (it == 1) "New directory".loc else "New directory {number}".loc("number" to it) }
                    .map(at::resolve).first { Disk.stat(it) == null }
                    .also(Disk::makeDirectories)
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
    suspend fun saveTarget(typed: String, io: kotlin.coroutines.CoroutineContext = Dispatchers.IO): FilePath? {
        val trimmed = typed.trim().removeSurrounding("\"")
        if (trimmed.isEmpty()) return null
        val path = read(trimmed)
        if (path.name.isEmpty()) {
            problem = nameProblem(trimmed.substringAfterLast('/').substringAfterLast('\\')) ?: "{name} is no file name".loc("name" to trimmed)
            return null
        }
        if (!within(path)) {
            problem = outside(path)
            return null
        }
        if (withContext(io) { isDirectory(path) }) {
            go(path)
            return null
        }
        nameProblem(path.name)?.let {
            problem = it
            return null
        }
        val extension = patterns.firstOrNull()?.takeIf { it.startsWith("*.") }?.substring(1)
        val named = if (extension != null && !allFiles && !matches(path.name)) path.sibling(path.name + extension) else path
        val parent = named.parent
        if (parent == null || !withContext(io) { isDirectory(parent) }) {
            problem = "There is no directory {directory} to save into".loc("directory" to (parent ?: named).shown)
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
            multiple && ctrl -> if (row.path in selected) selected - row.path else selected + row.path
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
    fun activate(index: Int): List<FilePath>? {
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
    suspend fun typed(text: String, io: kotlin.coroutines.CoroutineContext = Dispatchers.IO): List<FilePath>? {
        val trimmed = text.trim().removeSurrounding("\"")
        if (trimmed.isEmpty()) return null
        val path = read(trimmed)
        if (!within(path)) {
            problem = outside(path)
            return null
        }
        // A path on a slow or sleeping drive takes a while to look at: never on the interface's thread.
        val kind = withContext(io) { runCatching { Disk.kind(path) }.getOrNull() }
        when (kind) {
            FileKind.DIRECTORY -> go(path)
            FileKind.FILE -> return listOf(path)
            null -> problem = "There is no directory or file at {path}".loc("path" to path.shown)
        }
        return null
    }

    /** [typed] as a path: from the open directory where it is not absolute. */
    private fun read(typed: String): FilePath {
        val path = FilePath.of(typed)
        val at = dir ?: return Disk.absolute(path)
        // On Windows `\Games` is on the drive that is open, whose root is more than the `/` it starts with.
        if (path.root == "/" && at.root.length > 1) return FilePath.of(at.root + path.text.drop(1))
        return at.resolve(path)
    }

    companion object {
        /** The directory files were last chosen from in this run, where a picker given nowhere to start begins. */
        @Volatile
        var lastDirectory: FilePath? = null

        /**
         * Where a picker asked to start at [start] opens: there if a directory, its directory if a file, else where the last
         * one left off, or home. Kept within [root], where there is one, it opens at the root rather than outside it.
         * It looks at the disk, so is called off the interface's thread.
         */
        fun startDirectory(start: FilePath?, root: FilePath? = null): FilePath? {
            val inside = root?.let(Disk::absolute)
            val candidates = sequence {
                if (start != null) {
                    yield(start)
                    yield(start.parent)
                }
                yield(lastDirectory)
                yield(inside ?: userHome())
            }
            return candidates.filterNotNull().map(Disk::absolute)
                .filter { inside == null || it.startsWith(inside) }
                .firstOrNull(::isDirectory)
        }

        /** The directories in [dir], hidden ones left out, in natural order; none where it can't be read. */
        fun directories(dir: FilePath): List<FilePath> = runCatching {
            list(dir).filter { it.dir && !it.hidden }.sortedWith(NaturalOrder.compareBy(FileEntry::name)).map { it.path }
        }.getOrDefault(emptyList())

        /** The rows of [dir], unsorted. Rows whose attributes can't be read still show, as unknown size and date. */
        fun list(dir: FilePath): List<FileEntry> =
            Disk.browse(dir).map { FileEntry(it.path, it.path.name, it.isDirectory, it.size, it.modified, it.hidden) }

        /** The computer's drives, as its roots, such as `C:\` and `D:\`. */
        fun drives(): List<FileEntry> = Disk.roots().map { root -> FileEntry(root, driveName(root), true, -1L, 0L) }

        /** [root] as its row and the path's first step name it: `C:`, or `/`. */
        internal fun driveName(root: FilePath): String = root.shown.removeSuffix("\\").removeSuffix("/").ifEmpty { "/" }

        private fun isDirectory(path: FilePath): Boolean = runCatching { Disk.kind(path) == FileKind.DIRECTORY }.getOrDefault(false)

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

        private fun why(failure: Throwable): String = when ((failure as? FileProblem)?.reason) {
            FileProblem.Reason.DENIED -> "access is denied".loc
            FileProblem.Reason.MISSING -> "it is no longer there".loc
            else -> (failure as? FileProblem)?.why ?: failure.message ?: failure::class.simpleName.orEmpty()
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
