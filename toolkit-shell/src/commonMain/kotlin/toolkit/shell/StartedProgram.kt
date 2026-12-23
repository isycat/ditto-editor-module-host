package toolkit.shell

/**
 * The file of the program [name] says, as a terminal at [directory] would find it: a path as it is, or from [directory]
 * where it is not whole; a bare name in the directories of [path] (PATH), never in the current one. On [windows] a name
 * without a program's ending has each of [WINDOWS_ENDINGS] tried, so `code` is VS Code's `code.cmd`, which the system's
 * own start does not look for. Null where there is none, as [isProgram] says.
 */
internal fun findProgram(name: String, directory: String?, path: String, windows: Boolean, isProgram: (String) -> Boolean): String? {
    if (name.isEmpty()) return null
    val ended = !windows || WINDOWS_ENDINGS.any { name.endsWith(it, ignoreCase = true) }
    val names = if (ended) listOf(name) else WINDOWS_ENDINGS.map { name + it }
    fun isWhole(file: String) = file.startsWith('/') || windows && (file.startsWith('\\') || file.getOrNull(1) == ':')
    val isPath = '/' in name || windows && ('\\' in name || name.getOrNull(1) == ':')
    if (isPath) return names.map { if (directory == null || isWhole(it)) it else "$directory/$it" }.firstOrNull(isProgram)
    for (place in path.split(if (windows) ';' else ':')) {
        val at = place.trim('"').trimEnd('/', '\\')
        if (place.isEmpty()) continue
        names.map { "$at/$it" }.firstOrNull(isProgram)?.let { return it }
    }
    return null
}

/** What Windows starts as a program, in the order it looks for them. */
private val WINDOWS_ENDINGS = listOf(".com", ".exe", ".bat", ".cmd")

/**
 * The Windows command line that starts [program], a file, with [words]: [windowsCommandLine] for a program; for a batch
 * file, which cmd.exe runs and reads by rules of its own, one it reads no word of as a command of its own (`a&calc.kt`
 * is a file's name, not two commands). [commandProcessor] is cmd.exe's path. Fails where a word has a line's end or a NUL
 * in it, which cannot be given to a batch file.
 */
internal fun windowsProgramLine(program: String, words: List<String>, commandProcessor: String): String {
    val file = program.replace('/', '\\')
    if (!file.endsWith(".bat", ignoreCase = true) && !file.endsWith(".cmd", ignoreCase = true)) return windowsCommandLine(listOf(file) + words)
    // Extensions on, for the substring that takes a % away; ! left alone; no AutoRun of the person's.
    return windowsCommandLine(listOf(commandProcessor)) + " /e:ON /v:OFF /d /c \"" + (listOf(file) + words).joinToString(" ", transform = ::batchWord) + "\""
}

/**
 * [word] in quotes as cmd.exe and then the program the batch file hands it to both read it: a quote doubled, with the
 * backslashes before it, and a % kept from naming a variable by an empty piece of one before it (`%cd:~,%`).
 */
private fun batchWord(word: String): String = buildString {
    require(word.none { it == '\r' || it == '\n' || it == '\u0000' }) { "a batch file takes no word with a line's end in it" }
    append('"')
    var backslashes = 0
    for (c in word) {
        when (c) {
            '\\' -> backslashes++
            '"' -> {
                repeat(backslashes) { append('\\') }
                backslashes = 0
                append('"')
            }
            '%' -> {
                backslashes = 0
                append("%%cd:~,")
            }
            else -> backslashes = 0
        }
        append(c)
    }
    repeat(backslashes) { append('\\') }
    append('"')
}
