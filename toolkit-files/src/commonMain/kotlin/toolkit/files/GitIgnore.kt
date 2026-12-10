package toolkit.files

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Which files git ignores in the work tree that holds a directory, read as git reads it (gitignore(5)): every `.gitignore`
 * from the work tree's top down to the file, the deeper one deciding; then `.git/info/exclude`; then the person's own
 * excludes file (`core.excludesFile`, else `$XDG_CONFIG_HOME/git/ignore`, else `~/.config/git/ignore`). In each, the
 * last pattern that matches decides, `!` taking a file back; a file under an ignored directory stays ignored. Files git
 * tracks are not told apart from untracked ones: a file panel shows what the patterns say, as VS Code's does.
 *
 * Each ignore file is read once and again only when it changes, so asking about every row of a large tree costs a few
 * string matches a row. The files are read through a [FileStore] ([systemFiles] unless one is given), so the asks
 * suspend; [within] reads what bears on one directory and then answers each of its entries without waiting.
 */
class GitIgnore private constructor(
    /** The work tree's top: the directory holding `.git`. */
    val top: FilePath,
    private val gitDirectory: FilePath,
    private val home: FilePath?,
    private val environment: (String) -> String?,
    private val files: FileStore,
) {
    private class Rules(val stamp: Long?, val patterns: List<Pattern>)

    private val read = HashMap<FilePath, Rules>()
    private val reading = Mutex()

    /** Whether git ignores [path], a file or, where [directory] is given, a directory (else as the store says), in the work tree; false outside it. */
    suspend fun ignored(path: FilePath, directory: Boolean? = null): Boolean {
        val isDirectory = directory ?: (files.kind(path) == FileKind.DIRECTORY)
        if (!path.startsWith(top) || path == top) return false
        val parts = path.names.drop(top.names.size)
        // A directory ignored hides what it holds, which no pattern takes back.
        for (depth in 1 until parts.size) if (decides(parts.subList(0, depth), true)) return true
        return decides(parts, isDirectory)
    }

    /**
     * Whether git ignores each of [dir]'s entries, as [ignored] says, with the ignore files that bear on them read
     * once for them all: [ignored] asks after every `.gitignore` from the entry's directory to the top at every level of its
     * path, a file-system call each, which for a listing of a deep directory was most of the IDE's file tree's time.
     */
    suspend fun within(dir: FilePath): Within {
        val outside = !dir.startsWith(top)
        val parts: List<String> = if (outside) emptyList() else dir.names.drop(top.names.size)
        // The directory itself ignored, or one it lies in: then so is all it holds.
        val hidden = !outside && parts.isNotEmpty() && ignored(dir, true)
        // The patterns of each `.gitignore` from the directory up to the top, nearest first, and then git's own and the person's.
        val levels = if (outside || hidden) emptyList() else (parts.size downTo 0).map { level ->
            level to rules(parts.subList(0, level).fold(top) { at, part -> at.resolve(part) }.resolve(".gitignore"))
        }
        val global = if (outside || hidden) emptyList() else listOfNotNull(gitDirectory.resolve("info/exclude"), excludes()).map { rules(it) }
        return Within(outside, hidden, parts, levels, global)
    }

    /** What git ignores among one directory's entries ([within]). */
    inner class Within internal constructor(
        private val outside: Boolean,
        private val hidden: Boolean,
        private val parts: List<String>,
        private val levels: List<Pair<Int, List<Pattern>>>,
        private val global: List<List<Pattern>>,
    ) {
        /** Whether git ignores [name] in the directory, a directory itself where [directory]. */
        fun ignored(name: String, directory: Boolean): Boolean {
            if (outside) return false
            if (hidden) return true
            val entry = parts + name
            for ((level, patterns) in levels) match(patterns, entry.subList(level, entry.size), directory)?.let { return it }
            for (patterns in global) match(patterns, entry, directory)?.let { return it }
            return false
        }
    }

    /** Whether the patterns, nearest first, ignore the path [parts] from the top, a directory where [directory]. */
    private suspend fun decides(parts: List<String>, directory: Boolean): Boolean {
        // .gitignore files from the directory holding it up to the top: the nearest that matches decides.
        for (level in parts.size - 1 downTo 0) {
            val dir = parts.subList(0, level).fold(top) { at, part -> at.resolve(part) }
            match(rules(dir.resolve(".gitignore")), parts.subList(level, parts.size), directory)?.let { return it }
        }
        for (file in listOfNotNull(gitDirectory.resolve("info/exclude"), excludes())) {
            match(rules(file), parts, directory)?.let { return it }
        }
        return false
    }

    /** What the last of [patterns] matching [parts] (relative to the patterns' directory) says: true ignored, false taken back, null none matches. */
    private fun match(patterns: List<Pattern>, parts: List<String>, directory: Boolean): Boolean? {
        for (i in patterns.indices.reversed()) {
            val pattern = patterns[i]
            if (pattern.matches(parts, directory)) return !pattern.negated
        }
        return null
    }

    private suspend fun rules(file: FilePath): List<Pattern> {
        val stamp = runCatching { files.modified(file) }.getOrNull()
        val known = reading.withLock { read[file] }
        if (known != null && known.stamp == stamp) return known.patterns
        val patterns = if (stamp == null) emptyList() else runCatching { lines(file) }.getOrDefault(emptyList()).mapNotNull(Pattern::parse)
        reading.withLock { read[file] = Rules(stamp, patterns) }
        return patterns
    }

    private suspend fun lines(file: FilePath): List<String> = files.read(file).decodeToString().lines()

    /** The person's own excludes file, found once. */
    private var excludesFound = false
    private var excludesAt: FilePath? = null

    private suspend fun excludes(): FilePath? {
        if (!excludesFound) {
            excludesAt = excludesFile()
            excludesFound = true
        }
        return excludesAt
    }

    /** The person's own excludes file: `core.excludesFile` of the repository's config or theirs, else git's default. */
    private suspend fun excludesFile(): FilePath? {
        val configs = listOfNotNull(
            gitDirectory.resolve("config"),
            home?.resolve(".gitconfig"),
            xdgConfig()?.resolve("git/config"),
        )
        for (config in configs) {
            val value = coreValue(config, "excludesfile") ?: continue
            return expand(value)
        }
        return xdgConfig()?.resolve("git/ignore")
    }

    private fun xdgConfig(): FilePath? = environment("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }?.let { FilePath.of(it) } ?: home?.resolve(".config")

    private fun expand(value: String): FilePath? = runCatching {
        if (value.startsWith("~/") && home != null) home.resolve(value.substring(2)) else FilePath.of(value)
    }.getOrNull()

    /** The value of [key] in the `[core]` section of the git config [file], or null. */
    private suspend fun coreValue(file: FilePath, key: String): String? {
        val lines = runCatching { if (files.kind(file) == FileKind.FILE) lines(file) else null }.getOrNull() ?: return null
        var core = false
        var found: String? = null
        for (raw in lines) {
            val line = raw.trim()
            if (line.startsWith("[")) {
                core = line.removePrefix("[").substringBefore(']').trim().equals("core", ignoreCase = true)
                continue
            }
            if (!core || line.startsWith("#") || line.startsWith(";")) continue
            val name = line.substringBefore('=').trim()
            if (!name.equals(key, ignoreCase = true) || '=' !in line) continue
            found = line.substringAfter('=').trim().removeSurrounding("\"")
        }
        return found
    }

    /** One line of an ignore file. */
    internal class Pattern private constructor(
        private val segments: List<String>,
        /** Whether it is matched against the whole path from its directory (it had a slash before its end), not any name. */
        private val anchored: Boolean,
        private val directoryOnly: Boolean,
        val negated: Boolean,
    ) {
        fun matches(parts: List<String>, directory: Boolean): Boolean {
            if (directoryOnly && !directory) return false
            if (!anchored) return glob(segments[0], parts.last())
            return matchFrom(0, parts, 0)
        }

        private fun matchFrom(s: Int, parts: List<String>, p: Int): Boolean {
            if (s == segments.size) return p == parts.size
            val segment = segments[s]
            if (segment == "**") {
                // Any number of directories, none included.
                if (s == segments.size - 1) return p < parts.size
                for (next in p..parts.size) if (matchFrom(s + 1, parts, next)) return true
                return false
            }
            if (p == parts.size) return false
            return glob(segment, parts[p]) && matchFrom(s + 1, parts, p + 1)
        }

        companion object {
            /** The pattern a line of an ignore file holds, or null for a blank line or a comment. */
            fun parse(raw: String): Pattern? {
                var line = raw.removeSuffix("\r")
                if (line.isEmpty() || line.startsWith("#")) return null
                // Trailing spaces go, but for one escaped with a backslash.
                var end = line.length
                while (end > 0 && line[end - 1] == ' ' && !(end > 1 && line[end - 2] == '\\')) end--
                line = line.substring(0, end)
                var negated = false
                if (line.startsWith("!")) {
                    negated = true
                    line = line.substring(1)
                } else if (line.startsWith("\\!") || line.startsWith("\\#")) {
                    line = line.substring(1)
                }
                val directoryOnly = line.endsWith("/") && !line.endsWith("\\/")
                if (directoryOnly) line = line.trimEnd('/')
                if (line.isEmpty()) return null
                val anchored = '/' in line
                val segments = line.trimStart('/').split('/').filter { it.isNotEmpty() }
                if (segments.isEmpty()) return null
                return Pattern(segments, anchored, directoryOnly, negated)
            }

            /** Whether [name] matches the glob [pattern]: `*` any run, `?` one character, `[…]` a set, `\` the next character as itself; never a `/`. */
            internal fun glob(pattern: String, name: String): Boolean = glob(pattern, 0, name, 0)

            private fun glob(pattern: String, pi: Int, name: String, ni: Int): Boolean {
                var p = pi
                var n = ni
                while (p < pattern.length) {
                    when (val c = pattern[p]) {
                        '*' -> {
                            while (p < pattern.length && pattern[p] == '*') p++
                            if (p == pattern.length) return true
                            for (from in n..name.length) if (glob(pattern, p, name, from)) return true
                            return false
                        }
                        '?' -> {
                            if (n == name.length) return false
                            p++
                            n++
                        }
                        '[' -> {
                            val close = setEnd(pattern, p)
                            if (close < 0) {
                                if (n == name.length || name[n] != '[') return false
                                p++
                                n++
                            } else {
                                if (n == name.length || !inSet(pattern.substring(p + 1, close), name[n])) return false
                                p = close + 1
                                n++
                            }
                        }
                        '\\' -> {
                            val literal = if (p + 1 < pattern.length) pattern[p + 1] else '\\'
                            if (n == name.length || name[n] != literal) return false
                            p += 2
                            n++
                        }
                        else -> {
                            if (n == name.length || name[n] != c) return false
                            p++
                            n++
                        }
                    }
                }
                return n == name.length
            }

            private fun setEnd(pattern: String, open: Int): Int {
                var i = open + 1
                if (i < pattern.length && (pattern[i] == '!' || pattern[i] == '^')) i++
                if (i < pattern.length && pattern[i] == ']') i++
                while (i < pattern.length && pattern[i] != ']') i++
                return if (i < pattern.length) i else -1
            }

            private fun inSet(set: String, c: Char): Boolean {
                var negate = false
                var i = 0
                if (set.startsWith("!") || set.startsWith("^")) {
                    negate = true
                    i = 1
                }
                var found = false
                while (i < set.length) {
                    val from = set[i]
                    if (i + 2 < set.length && set[i + 1] == '-') {
                        if (c in from..set[i + 2]) found = true
                        i += 3
                    } else {
                        if (c == from) found = true
                        i++
                    }
                }
                return found != negate
            }
        }
    }

    companion object {
        /**
         * The rules of the work tree holding [dir], or null where it is in none: the nearest directory up from it holding
         * `.git` (a directory, or a file naming one, as a linked work tree's).
         */
        suspend fun of(
            dir: FilePath,
            home: FilePath? = userHomeDirectory()?.let { FilePath.of(it) },
            environment: (String) -> String? = ::systemEnvironment,
            files: FileStore = systemFiles,
        ): GitIgnore? {
            var at: FilePath? = dir
            while (at != null) {
                val git = at.resolve(".git")
                when (files.kind(git)) {
                    FileKind.DIRECTORY -> return GitIgnore(at, git, home, environment, files)
                    FileKind.FILE -> {
                        val named = runCatching { files.read(git).decodeToString().lines().firstOrNull { it.startsWith("gitdir:") } }.getOrNull()
                            ?.substringAfter("gitdir:")?.trim()?.let { at.resolve(it) }
                        return GitIgnore(at, named ?: git, home, environment, files)
                    }
                    null -> Unit
                }
                at = at.parent
            }
            return null
        }
    }
}
