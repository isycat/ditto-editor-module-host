package toolkit.ui.spell

internal actual fun spellList(name: String): List<String> {
    val stream = SpellLexicon::class.java.getResourceAsStream(name) ?: error("no word list $name beside SpellLexicon")
    return (if (name.endsWith(".gz")) java.util.zip.GZIPInputStream(stream) else stream).bufferedReader(Charsets.UTF_8).useLines { it.toList() }
}
