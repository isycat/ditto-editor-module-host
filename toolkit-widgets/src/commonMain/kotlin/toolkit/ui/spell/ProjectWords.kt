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
        code(code, 0, into, stopAtBrace = false)
    }

    /** Reads code from [from] to its end, or to the `}` that closes a template where [stopAtBrace]: the index after. */
    private fun code(code: CharSequence, from: Int, into: MutableSet<String>, stopAtBrace: Boolean): Int {
        var i = from
        var depth = 0
        val n = code.length
        while (i < n) {
            val c = code[i]
            when {
                c == '/' && i + 1 < n && code[i + 1] == '/' -> i = code.indexOf('\n', i).let { if (it < 0) n else it }
                c == '/' && i + 1 < n && code[i + 1] == '*' -> i = code.indexOf("*/", i + 2).let { if (it < 0) n else it + 2 }
                c == '"' -> i = string(code, i, into)
                c == '\'' -> {
                    // A character, or a lifetime or label (`'a`) where no closing quote follows on the line.
                    var j = i + 1
                    while (j < n && code[j] != '\'' && code[j] != '\n') j += if (code[j] == '\\') 2 else 1
                    i = if (j < n && code[j] == '\'' && j - i <= 8) j + 1 else i + 1
                }
                c == '{' -> { depth++; i++ }
                c == '}' -> {
                    if (stopAtBrace && depth == 0) return i + 1
                    depth--
                    i++
                }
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
        return n
    }

    /** Passes over the string at [from] (`"…"` or `"""…"""`), reading the code of its templates: the index after it. */
    private fun string(code: CharSequence, from: Int, into: MutableSet<String>): Int {
        val raw = code.startsWith("\"\"\"", from)
        var i = from + if (raw) 3 else 1
        val n = code.length
        while (i < n) {
            val c = code[i]
            when {
                raw && code.startsWith("\"\"\"", i) -> return i + 3
                !raw && c == '"' -> return i + 1
                !raw && c == '\n' -> return i + 1
                !raw && c == '\\' -> i += 2
                c == '$' && i + 1 < n && code[i + 1] == '{' -> i = code(code, i + 2, into, stopAtBrace = true)
                else -> i++
            }
        }
        return n
    }

    /** The parts of a name ([SpellWords]' camelCase and snake_case reading), kept where they look like words. */
    fun parts(name: String, into: MutableSet<String>) {
        for (word in SpellWords.find(name)) {
            val w = word.text
            if (w.length >= 3 && w.any { it.lowercaseChar() in SpellSession.VOWELS }) into += w.lowercase()
        }
    }
}
