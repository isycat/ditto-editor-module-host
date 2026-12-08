package toolkit.files

/**
 * Where a file or directory is, on any platform: its address with `/` between names, normalised (no `.`, no `..` that
 * can be taken back, no doubled or trailing `/`), so two paths to one place are equal. Absolute where it starts at a
 * root, `/` or a Windows drive (`C:/`); a browser's files are absolute within their store. The JVM converts with
 * `Path.filePath` and `FilePath.path`.
 */
class FilePath private constructor(
    /** The address, as [of] normalised it. */
    val text: String,
) : Comparable<FilePath> {
    /** Where it starts: `/`, a drive's `C:/`, or "" for a relative path. */
    val root: String get() = rootOf(text)

    val isAbsolute: Boolean get() = root.isNotEmpty()

    /** The names after the root, outermost first. */
    val names: List<String> get() = text.substring(root.length).split('/').filter { it.isNotEmpty() }

    /** The last name: the file's or directory's own, "" for a root. */
    val name: String get() = names.lastOrNull().orEmpty()

    /** What follows the name's last `.`, "" where there is none (or only a leading one, as in `.gitignore`). */
    val extension: String get() = name.lastIndexOf('.').takeIf { it > 0 }?.let { name.substring(it + 1) }.orEmpty()

    /** The name without its [extension] and its `.`. */
    val nameWithoutExtension: String get() = if (extension.isEmpty()) name else name.dropLast(extension.length + 1)

    /** The directory it is in; null for a root and for a relative path of one name. */
    val parent: FilePath?
        get() {
            val names = names
            if (names.isEmpty() || (names.size == 1 && root.isEmpty())) return null
            return FilePath(root + names.dropLast(1).joinToString("/"))
        }

    /** [other] read from here: itself where it is absolute, else its names after these. */
    fun resolve(other: String): FilePath = of(other).let { if (it.isAbsolute || text.isEmpty()) it else of("$text/${it.text}") }

    /** [other] read from here, as [resolve] reads a text. */
    fun resolve(other: FilePath): FilePath = resolve(other.text)

    /** A path beside this one, in the same directory, named [name]. */
    fun sibling(name: String): FilePath = parent?.resolve(name) ?: of(root + name)

    /** Whether [other] is this path or within it. */
    fun startsWith(other: FilePath): Boolean = text == other.text || text.startsWith(if (other.text.endsWith('/')) other.text else other.text + "/")

    /** Its address relative to [base], which it is within ([startsWith]); "" where they are the same. */
    fun relativeTo(base: FilePath): String {
        require(startsWith(base)) { "$text is not within ${base.text}" }
        return text.substring(base.text.length).trimStart('/')
    }

    override fun compareTo(other: FilePath): Int = text.compareTo(other.text)

    override fun equals(other: Any?): Boolean = other is FilePath && other.text == text

    override fun hashCode(): Int = text.hashCode()

    override fun toString(): String = text

    companion object {
        /** [text] as a path: `\` read as `/`, then normalised. */
        fun of(text: String): FilePath {
            val slashed = text.replace('\\', '/')
            val root = rootOf(slashed)
            val names = ArrayList<String>()
            for (name in slashed.substring(root.length).split('/')) {
                when {
                    name.isEmpty() || name == "." -> {}
                    name == ".." && names.isNotEmpty() && names.last() != ".." -> names.removeAt(names.size - 1)
                    name == ".." && root.isNotEmpty() -> {}
                    else -> names += name
                }
            }
            return FilePath(root + names.joinToString("/"))
        }

        private fun rootOf(text: String): String = when {
            text.length >= 2 && text[1] == ':' && text[0].isLetter() && (text.length == 2 || text[2] == '/') -> text[0].uppercaseChar() + ":/"
            text.startsWith('/') -> "/"
            else -> ""
        }
    }
}
