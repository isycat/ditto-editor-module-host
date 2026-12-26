package toolkit.files

/**
 * Where a file or directory is, on any platform: its address with `/` between names, normalised (no `.`, no `..` that
 * can be taken back, no doubled or trailing `/`), so two paths to one place are equal. Absolute where it starts at a
 * root, `/` or a Windows drive (`C:/`); a browser's files are absolute within their store. The JVM converts with
 * `Path.filePath` and `FilePath.path`.
 *
 * On Windows a network share is a root too (`//server/share/`, as `\\server\share` reads), a path written for
 * Windows' own calls (`\\?\C:\games`, `\\?\UNC\server\share`) is the path it names, and two paths that differ only
 * in the case of their letters are equal, as they are one place there: [text] keeps the letters as they were given.
 */
class FilePath private constructor(
    /** The address, as [of] normalised it. */
    val text: String,
    /** Whether it is read as Windows reads paths. */
    private val windows: Boolean,
) : Comparable<FilePath> {
    /** What two paths to one place share: [text], with every letter in capitals where case does not tell paths apart. */
    private val key: String = if (windows) capitals(text) else text

    /** Where it starts: `/`, a drive's `C:/`, on Windows a share's `//server/share/`, or "" for a relative path. */
    val root: String get() = text.substring(0, rootLength(text, windows))

    val isAbsolute: Boolean get() = root.isNotEmpty()

    /** The names after the root, outermost first. */
    val names: List<String> get() = text.substring(root.length).split('/').filter { it.isNotEmpty() }

    /** The last name: the file's or directory's own, "" for a root. */
    val name: String get() = text.substring(maxOf(rootLength(text, windows), text.lastIndexOf('/') + 1))

    /** What follows the name's last `.`, "" where there is none (or only a leading one, as in `.gitignore`). */
    val extension: String get() = name.lastIndexOf('.').takeIf { it > 0 }?.let { name.substring(it + 1) }.orEmpty()

    /** The name without its [extension] and its `.`. */
    val nameWithoutExtension: String get() = if (extension.isEmpty()) name else name.dropLast(extension.length + 1)

    /** The directory it is in; null for a root and for a relative path of one name. */
    val parent: FilePath?
        get() {
            val root = rootLength(text, windows)
            val end = text.lastIndexOf('/')
            return when {
                text.length == root -> null
                end >= root -> FilePath(text.substring(0, end), windows)
                root > 0 -> FilePath(text.substring(0, root), windows)
                else -> null
            }
        }

    /** [other] read from here: itself where it is absolute, else its names after these. */
    fun resolve(other: String): FilePath {
        // A name, or names, as they are written already: nothing of either is to be read again, as when a directory is listed.
        if (text.isNotEmpty() && isPlain(other)) return FilePath(joined(other), windows)
        return of(other, windows).let { if (it.isAbsolute || text.isEmpty()) it else of(joined(it.text), windows) }
    }

    /** [names] after these, one `/` between: after the root `/` too, where two would start a share on Windows. */
    private fun joined(names: String): String = if (text.endsWith('/')) text + names else "$text/$names"

    /** [other] read from here, as [resolve] reads a text. */
    fun resolve(other: FilePath): FilePath = resolve(other.text)

    /** A path beside this one, in the same directory, named [name]. */
    fun sibling(name: String): FilePath = parent?.resolve(name) ?: of(root + name, windows)

    /** Whether [other] is this path or within it. */
    fun startsWith(other: FilePath): Boolean = key == other.key || key.startsWith(if (other.key.endsWith('/')) other.key else other.key + "/")

    /** Its address relative to [base], which it is within ([startsWith]); "" where they are the same. */
    fun relativeTo(base: FilePath): String {
        require(startsWith(base)) { "$text is not within ${base.text}" }
        return text.substring(base.text.length).trimStart('/')
    }

    override fun compareTo(other: FilePath): Int = key.compareTo(other.key)

    override fun equals(other: Any?): Boolean = other is FilePath && other.key == key

    override fun hashCode(): Int = key.hashCode()

    override fun toString(): String = text

    companion object {
        /** [text] as a path: `\` read as `/`, then normalised. */
        fun of(text: String): FilePath = of(text, windowsPaths)

        /** [text] as a path, read as Windows reads paths where [windows]. */
        internal fun of(text: String, windows: Boolean): FilePath {
            val slashed = text.replace('\\', '/').let { if (windows) withoutLiteralPrefix(it) else it }
            val rootLength = rootLength(slashed, windows)
            val start = slashed.substring(0, rootLength)
            val root = when {
                // A drive's letter is a capital, and its root has its `/` though the text may end at the colon.
                rootLength in 2..3 && slashed[1] == ':' -> slashed[0].uppercaseChar() + ":/"
                // A share's root has its `/` though the text may end at the share's name.
                rootLength > 1 && !start.endsWith('/') -> "$start/"
                else -> start
            }
            val names = ArrayList<String>()
            for (name in slashed.substring(rootLength).split('/')) {
                when {
                    name.isEmpty() || name == "." -> {}
                    name == ".." && names.isNotEmpty() && names.last() != ".." -> names.removeAt(names.size - 1)
                    name == ".." && root.isNotEmpty() -> {}
                    else -> names += name
                }
            }
            return FilePath(root + names.joinToString("/"), windows)
        }

        /** Whether [text] is names after no root, as [of] writes them: each with one `/` between, none `.` or `..`. */
        private fun isPlain(text: String): Boolean {
            if (text.length >= 2 && text[1] == ':' && text[0].isLetter()) return false
            var start = 0
            for (at in 0..text.length) {
                if (at < text.length && text[at] == '\\') return false
                if (at < text.length && text[at] != '/') continue
                val length = at - start
                if (length == 0 || length <= 2 && text[start] == '.' && text[at - 1] == '.') return false
                start = at + 1
            }
            return true
        }

        /**
         * How many characters of [text], slashed, are its root: 1 for `/`, 3 for a drive's `C:/` (2 where the text ends
         * at the colon), a share's `//server/share/` where [windows], 0 for a relative path.
         */
        private fun rootLength(text: String, windows: Boolean): Int {
            if (text.length >= 2 && text[1] == ':' && text[0].isLetter() && (text.length == 2 || text[2] == '/')) return minOf(3, text.length)
            if (windows && text.startsWith("//")) shareLength(text)?.let { return it }
            return if (text.startsWith('/')) 1 else 0
        }

        /**
         * The length of the share [text] starts with, `//server/share` with the `/` that follows where there is one; null
         * where it names no server and share, which is then read as any path from `/`.
         */
        private fun shareLength(text: String): Int? {
            val server = text.indexOf('/', 2).takeIf { it > 2 } ?: return null
            if (server + 1 >= text.length || text[server + 1] == '/') return null
            val share = text.indexOf('/', server + 1)
            return if (share < 0) text.length else share + 1
        }

        /**
         * [text] without the prefix that has Windows' own calls take a path as written: `//?/C:/games` is `C:/games`,
         * `//?/UNC/server/share` is `//server/share`. Anything else after the prefix, as a volume by its number, stays.
         */
        private fun withoutLiteralPrefix(text: String): String {
            if (!text.startsWith("//?/")) return text
            val rest = text.substring(4)
            return when {
                rest.length >= 4 && rest.substring(0, 4).equals("UNC/", ignoreCase = true) -> "//" + rest.substring(4)
                rest.length >= 2 && rest[1] == ':' && rest[0].isLetter() -> rest
                else -> text
            }
        }

        /** [text] with each letter its capital, one for one, as Windows compares names. */
        private fun capitals(text: String): String {
            var same = true
            for (c in text) if (c.uppercaseChar() != c) { same = false; break }
            if (same) return text
            return buildString(text.length) { for (c in text) append(c.uppercaseChar()) }
        }
    }
}

/** Whether a file named [name] is one of [patterns], as a file dialog has them: `*.note`, any case, or `*` for any file. */
fun fileNameMatches(name: String, patterns: List<String>): Boolean =
    patterns.any { it == "*" || it == "*.*" || name.endsWith(it.removePrefix("*"), ignoreCase = true) }
