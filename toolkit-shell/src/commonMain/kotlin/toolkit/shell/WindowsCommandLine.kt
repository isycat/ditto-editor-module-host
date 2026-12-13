package toolkit.shell

/**
 * [words] as one Windows command line, quoted the way the C runtime's argument parser reads them back as the same words:
 * a word with a space, tab or quote (or none at all) in quotes, its quotes escaped, the backslashes before a quote doubled.
 */
fun windowsCommandLine(words: List<String>): String = words.joinToString(" ") { word ->
    if (word.isNotEmpty() && word.none { it == ' ' || it == '\t' || it == '"' || it == '\n' }) return@joinToString word
    buildString {
        append('"')
        var backslashes = 0
        for (c in word) {
            when (c) {
                '\\' -> backslashes++
                '"' -> {
                    repeat(backslashes * 2 + 1) { append('\\') }
                    backslashes = 0
                    append('"')
                }
                else -> {
                    repeat(backslashes) { append('\\') }
                    backslashes = 0
                    append(c)
                }
            }
        }
        repeat(backslashes * 2) { append('\\') }
        append('"')
    }
}
