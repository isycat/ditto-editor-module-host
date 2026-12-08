package ditto.gradle

/**
 * Windows' argument rules, for a build that starts a program with arguments: Windows hands a program one command line,
 * not a list, and the program splits it again. Java writes the line from a list by quoting an argument with a space or
 * tab in it, and nothing more: a double quote within an argument is not escaped, so the program's split takes it as a
 * quote and drops it (`settle:{"seconds":120}` arrives as `settle:{seconds:120}`). [check] fails, on every system, an
 * argument that would not arrive whole, so a build that passes here passes on Windows too.
 */
object WindowsArguments {
    /** The command line Java on Windows writes for [arguments] (ProcessImpl: quoted where a space or tab is). */
    fun line(arguments: List<String>): String = arguments.joinToString(" ") { argument ->
        when {
            argument.length >= 2 && argument.startsWith('"') && argument.endsWith('"') -> argument
            argument.isEmpty() || argument.any { it == ' ' || it == '\t' } -> "\"" + argument + (if (argument.endsWith('\\')) "\\" else "") + "\""
            else -> argument
        }
    }

    /** [line] split as a Windows program's C runtime splits it (CommandLineToArgvW's rules, after the program's name). */
    fun split(line: String): List<String> {
        val arguments = ArrayList<String>()
        val current = StringBuilder()
        var quoted = false
        var started = false
        var at = 0
        while (at < line.length) {
            val c = line[at]
            when {
                c == '\\' -> {
                    var slashes = 0
                    while (at < line.length && line[at] == '\\') { slashes++; at++ }
                    if (at < line.length && line[at] == '"') {
                        repeat(slashes / 2) { current.append('\\') }
                        if (slashes % 2 == 1) { current.append('"'); at++ }
                    } else {
                        repeat(slashes) { current.append('\\') }
                    }
                    started = true
                    continue
                }
                c == '"' -> {
                    // Two quotes within quotes are one quote, written.
                    if (quoted && at + 1 < line.length && line[at + 1] == '"') { current.append('"'); at++ } else quoted = !quoted
                    started = true
                }
                (c == ' ' || c == '\t') && !quoted -> {
                    if (started) { arguments += current.toString(); current.clear(); started = false }
                }
                else -> { current.append(c); started = true }
            }
            at++
        }
        if (started) arguments += current.toString()
        return arguments
    }

    /** Fails, saying which, where an argument of [arguments] would not reach a program on Windows as it is. */
    fun check(arguments: List<String>, what: String) {
        val wrong = arguments.filter { split(line(listOf(it))) != listOf(it) }
        require(wrong.isEmpty()) {
            "$what: Windows would not hand ${wrong.joinToString { "`$it`" }} to the program as written (a double quote in an argument is dropped there); write it without one"
        }
    }
}
