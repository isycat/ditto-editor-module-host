package toolkit.ui.spell

/** The word lists a program gave ([useSpellLists]), by name. */
private var given: Map<String, List<String>> = emptyMap()

/**
 * Gives the spell checking its word lists, by name as the JVM's jar holds them (`technical-words.txt`,
 * `vendor/cspell-words.txt.gz`, `vendor/typos.txt.gz`), each as its lines, unpacked: a program reads them from beside
 * itself, as it does Toolkit Symbols, before its first check. A list not given is empty.
 */
fun useSpellLists(lists: Map<String, List<String>>) {
    given = lists
}

internal actual fun spellList(name: String): List<String> = given[name].orEmpty()
