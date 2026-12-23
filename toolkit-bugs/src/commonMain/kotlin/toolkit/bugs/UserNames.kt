package toolkit.bugs

/**
 * [text] with people's names taken out of the paths of home directories (`/Users/ada/notes` reads
 * `/Users/[user]/notes`), as everything sent online is: on Windows, macOS and Linux, whichever way the slashes lean,
 * doubled or not, whoever's home it is, and the person's own [home] wherever it stands.
 */
internal fun withoutUserNames(text: String, home: String? = bugEnv("USERPROFILE") ?: bugEnv("HOME")): String {
    var said = text
    for (homes in listOfNotNull(home?.let(::ownHome), ON_A_DRIVE, ELSEWHERE)) said = homes.replace(said) { it.groupValues[1] + USER }
    return said
}

/** What stands in a person's name's place. */
private const val USER = "[user]"

/** A name in a path up to its first space or slash, or what else ends a path in a sentence. */
private const val NAME = """[^\s/\\:*?"<>|,;()']+"""

/** Windows' homes on a drive (`C:\Users\Ada Lovelace\`), whose names may hold spaces up to the slash after them. */
private val ON_A_DRIVE = Regex("""(\b[a-z]:[/\\]+(?:users|home)[/\\]+)(?:[^/\\:*?"<>|\r\n\t]{1,64}(?=[/\\])|$NAME)""", RegexOption.IGNORE_CASE)

/** `Users` anywhere in a path, and Linux's `home` where one begins: a source directory called home keeps its files' names. */
private val ELSEWHERE = Regex("""([/\\]users[/\\]+|(?<![\w.\-])[/\\]+home[/\\]+)$NAME""", RegexOption.IGNORE_CASE)

/** The person's own home directory, [home], in any slashes: what leads to its name, then the name. */
private fun ownHome(home: String): Regex? {
    val parts = home.split('/', '\\').filter { it.isNotEmpty() && !it.endsWith(':') }
    // One at a disk's root (`/root`) is looked for where a path begins alone: its name is any directory's.
    val lead = when (parts.size) {
        0 -> return null
        1 -> """(?<![\w.\-])[/\\]+"""
        else -> parts.dropLast(1).joinToString("") { """[/\\]+""" + escaped(it) } + """[/\\]+"""
    }
    return Regex("($lead)${escaped(parts.last())}" + """(?![\w\-])""", RegexOption.IGNORE_CASE)
}

/** [text] as a pattern of itself. */
private fun escaped(text: String) = text.map { if (it.isLetterOrDigit() || it == '_' || it == ' ') "$it" else "\\$it" }.joinToString("")
