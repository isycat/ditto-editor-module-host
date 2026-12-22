package toolkit.ui.spell

import toolkit.files.FileKind
import toolkit.files.FilePath
import toolkit.files.FileProblem
import toolkit.files.FileStore
import toolkit.files.systemFiles
import toolkit.files.walk

/**
 * The words a project's own names are made of, which its prose is right to use: the parts of the identifiers in its
 * code (`SkinnedMeshRetargeter` gives `skinned`, `mesh`, `retargeter`; `blend_space` gives `blend`, `space`), the
 * names of its files (assets as well as code), and the class names of the libraries it is built against (the engine's among them). Comments and
 * strings are not read, as a typo in them is still one. Parts shorter than three letters, or with no vowel, are left
 * out: [SpellSession] reads those as abbreviations already.
 */
object ProjectWords {
    /** Code files read for identifiers, by extension: languages whose comments are `//` and `/* */` and strings `"` alone (not Rust's raw strings, C#'s verbatim ones or JavaScript's templates). */
    private val CODE = setOf("kt", "kts", "java", "slang", "msl", "hlsl", "glsl", "zig", "c", "h", "cpp", "hpp")

    /** Directories never read: what builds and tools write, and version control. */
    private val SKIPPED = setOf("build", "out", "target", "node_modules", ".git", ".gradle", ".idea", ".kotlin", ".${toolkit.files.Product.id}")

    /** At most this much code is read of one project, so a huge tree costs a bounded time; every file's name is read still. */
    private const val MAX_BYTES = 64L shl 20

    /** The words of the project at [root] and of [libraries] (jars), each once, read from [files]. Reads files: not on a frame thread. */
    suspend fun of(root: FilePath?, libraries: List<FilePath> = emptyList(), files: FileStore = systemFiles): Set<String> {
        val words = HashSet<String>()
        if (root != null && files.kind(root) == FileKind.DIRECTORY) readTree(root, files, words)
        for (jar in libraries) if (jar.name.endsWith(".jar") && files.kind(jar) == FileKind.FILE) {
            val names = try {
                jarEntryNames(jar, files)
            } catch (_: FileProblem) {
                continue
            }
            for (name in names) if (name.endsWith(".class")) for (part in name.removeSuffix(".class").split('/', '$')) parts(part, words)
        }
        return words
    }

    private suspend fun readTree(root: FilePath, files: FileStore, into: MutableSet<String>) {
        var budget = MAX_BYTES
        val entries = files.walk(root) { it.path.name !in SKIPPED && !it.path.name.startsWith('.') }
        val names = HashSet<String>()
        for (entry in entries) {
            if (entry.kind != FileKind.FILE) continue
            val name = entry.path.name
            parts(name.substringBeforeLast('.'), into)
            if (name.substringAfterLast('.', "").lowercase() in CODE && entry.size <= budget) {
                budget -= entry.size
                try {
                    identifiers(files.read(entry.path).decodeToString(), names)
                } catch (_: FileProblem) {
                    // Gone or unreadable since it was listed.
                }
            }
        }
        for (name in names) parts(name, into)
    }

    /** The identifiers of [code] outside its comments, strings and characters, whole; a template's code (`${…}`) is code. */
    fun identifiers(code: CharSequence, into: MutableSet<String>) {
        // The templates open around the place read, innermost last: whether each one's string is raw, and how many braces
        // are open in its code. A stack of their own, not the thread's: natively a stack that runs out ends the program.
        val templates = ArrayList<Template>()
        var depth = 0
        var i = 0
        val n = code.length

        /** Past the string whose text is at [from], or to the code of its next template. */
        fun string(from: Int, raw: Boolean) {
            val end = stringEnd(code, from, raw)
            i = minOf(end, n)
            if (end < n && code[end] == '$') {
                templates += Template(raw, depth)
                depth = 0
                i = end + 2
            } else if (end < n) i = end + if (raw) 3 else 1
        }
        while (i < n) {
            val c = code[i]
            when {
                c == '/' && i + 1 < n && code[i + 1] == '/' -> i = code.indexOf('\n', i).let { if (it < 0) n else it }
                c == '/' && i + 1 < n && code[i + 1] == '*' -> i = code.indexOf("*/", i + 2).let { if (it < 0) n else it + 2 }
                c == '"' -> code.startsWith("\"\"\"", i).let { raw -> string(i + if (raw) 3 else 1, raw) }
                c == '\'' -> {
                    // A character, or a lifetime or label (`'a`) where no closing quote follows on the line.
                    var j = i + 1
                    while (j < n && code[j] != '\'' && code[j] != '\n') j += if (code[j] == '\\') 2 else 1
                    i = if (j < n && code[j] == '\'' && j - i <= 8) j + 1 else i + 1
                }
                c == '{' -> { depth++; i++ }
                c == '}' && depth == 0 && templates.isNotEmpty() -> {
                    val template = templates.removeAt(templates.lastIndex)
                    depth = template.depth
                    string(i + 1, template.raw)
                }
                c == '}' -> { depth--; i++ }
                c.isLetter() || c == '_' -> {
                    var j = i + 1
                    while (j < n && (code[j].isLetterOrDigit() || code[j] == '_')) j++
                    into += code.subSequence(i, j).toString()
                    i = j
                }
                c.isDigit() -> {
                    var j = i + 1
                    while (j < n && (code[j].isLetterOrDigit() || code[j] == '_' || code[j] == '.')) j++
                    i = j
                }
                else -> i++
            }
        }
    }

    /** A template being read: whether its string is raw (`"""`), and the braces open in the code its string stands in. */
    private class Template(val raw: Boolean, val depth: Int)

    /** Where the text of a string from [from] ends: at its closing quotes (or line end, where not [raw]), or at the `$` of a template's `${`; [code]'s end, or past it, where neither comes. */
    private fun stringEnd(code: CharSequence, from: Int, raw: Boolean): Int {
        var i = from
        val n = code.length
        while (i < n) {
            val c = code[i]
            when {
                raw && code.startsWith("\"\"\"", i) -> return i
                !raw && (c == '"' || c == '\n') -> return i
                !raw && c == '\\' -> i += 2
                c == '$' && i + 1 < n && code[i + 1] == '{' -> return i
                else -> i++
            }
        }
        return i
    }

    /** The parts of a name ([SpellWords]' camelCase and snake_case reading), kept where they look like words. */
    fun parts(name: String, into: MutableSet<String>) {
        for (word in SpellWords.find(name)) {
            val w = word.text
            if (w.length >= 3 && w.any { it.lowercaseChar() in SpellSession.VOWELS }) into += w.lowercase()
        }
    }
}
