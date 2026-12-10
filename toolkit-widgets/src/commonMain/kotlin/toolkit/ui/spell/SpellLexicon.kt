package toolkit.ui.spell

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * The words an engine's text is right to hold that a system's dictionary cannot be expected to know: cspell's
 * dictionaries of software terms, products and programming languages ([VENDORED], about 50,000 words), the program's own
 * vocabulary of graphics, audio and game tools (`technical-words.txt`, kept with this file), and the project's own words, read from its code ([ProjectWords]). Each is known in its forms as well: plurals, `-ed`,
 * `-ing`, `-er`, `-ly`, `-isation`, and `-ise` and `-ize` alike (`retargeters`, `inertialised`, `swapchains`). The
 * system's checker is asked about everything else, and Add to dictionary still goes to it.
 */
class SpellLexicon(technical: Collection<String> = TECHNICAL, private val vendored: Set<String> = VENDORED, private val typos: Set<String> = TYPOS) {
    private val technical: Set<String> = technical.mapTo(HashSet(technical.size * 2)) { normal(it) }

    private val adding = SynchronizedObject()

    @kotlin.concurrent.Volatile
    private var project: Set<String> = emptySet()

    /** The words of the projects read this run ([ProjectWords]): known from now on, as they are and as plurals. */
    fun addProject(words: Collection<String>) {
        synchronized(adding) {
            project = HashSet<String>(project.size + words.size).apply { addAll(project); words.mapTo(this) { normal(it) } }
        }
    }

    /** How many words are known: technical, vendored and the projects'. */
    val size: Int get() = technical.size + vendored.size + project.size

    /**
     * Whether [word] is one of the words known, whatever its case: a technical word in any of its forms, a project's
     * word as it is or as a plural. A project's names are read as they are written, so a word's other forms are not
     * taken from them: `begin` in a name does not make `begining` right.
     */
    fun knows(word: String): Boolean = knows(word, vendor = true)

    /** Whether [word] is the program's technical vocabulary or a project's, leaving out the vendored lists (which hold plain English too). */
    fun knowsOwn(word: String): Boolean = knows(word, vendor = false)

    private fun knows(word: String, vendor: Boolean): Boolean {
        val w = normal(word)
        if (w in technical || w in project || (vendor && w in vendored)) return true
        if (w.length > 4 && w.endsWith("s") && (plural(w, 1, vendor) || (w.endsWith("es") && plural(w, 2, vendor)))) return true
        for ((suffix, replacement) in SUFFIXES) {
            // A stem of four letters or more: a short one (`lat`, `cel`) would make its typos right (`lated`, `celing`).
            if (w.length - suffix.length + replacement.length < 4 || !w.endsWith(suffix)) continue
            val bare = w.substring(0, w.length - suffix.length)
            // A plural's ending is the one its stem takes: `meshes`, `vertices`, never `meshs`; an `e` is not kept before `-ing` (`outlineing`).
            if (suffix == "s" && sibilant(bare)) continue
            if (suffix == "es" && !sibilant(bare)) continue
            if ((suffix == "ing" || suffix == "ed") && replacement.isEmpty() && bare.endsWith("e")) continue
            if (bare + replacement in technical) return true
        }
        return false
    }

    /** Whether [w] is the plural, by [ending] letters, of a project's or vendored word, with the ending its stem takes (`meshes`, never `meshs`). */
    private fun plural(w: String, ending: Int, vendor: Boolean): Boolean = w.dropLast(ending).let { stem ->
        sibilant(stem) == (ending == 2) && (stem in project || (vendor && stem in vendored))
    }

    private fun sibilant(stem: String) = stem.endsWith("s") || stem.endsWith("x") || stem.endsWith("z") || stem.endsWith("sh") || stem.endsWith("ch")

    /** Whether [word] is a misspelling typos-dict knows ([TYPOS]): the layer never lets one through, the system decides. */
    fun isTypo(word: String): Boolean {
        val w = word.lowercase().replace('’', '\'').removeSuffix("'s")
        // The program's own vocabulary is chosen word by word, so it holds over typos-dict (`lod`, `metalness`).
        return w in typos && normal(w) !in technical
    }

    companion object {
        /**
         * The words of cspell's dictionaries (MIT; `vendor/SOURCES.txt` names each package and version), read once:
         * software terms, companies and products, and the words of the languages a project's code and tools are written
         * in. Known as they are and as plurals, as cspell lists every other form itself. Remade by `scripts/spell-words.py`.
         */
        /** About 96,000 misspellings seen in code and prose (typos-dict, MIT or Apache-2.0), read once. */
        val TYPOS: Set<String> by lazy { spellList("vendor/typos.txt.gz").filter(String::isNotEmpty).toHashSet() }

        /**
         * The words of cspell's dictionaries (MIT; `vendor/SOURCES.txt` names each package and version), read once:
         * software terms, companies and products, and the words of the languages a project's code and tools are written
         * in. Known as they are and as plurals, as cspell lists every other form itself. Remade by `scripts/spell-words.py`.
         */
        val VENDORED: Set<String> by lazy { spellList("vendor/cspell-words.txt.gz").filter(String::isNotEmpty).mapTo(HashSet(65_536)) { normal(it) } }

        /** The technical vocabulary, read once from `technical-words.txt`: `#` starts a comment. */
        val TECHNICAL: List<String> by lazy {
            spellList("technical-words.txt").flatMap { it.substringBefore('#').split(' ', '\t', ',') }.map(String::trim).filter(String::isNotEmpty).toList()
        }

        /** Endings a word is known through, each with what its stem ends with instead, longest first. */
        private val SUFFIXES = listOf(
            "isations" to "ise", "isation" to "ise", "ications" to "y", "ication" to "y", "ations" to "e", "ation" to "e",
            "ically" to "ic", "ables" to "e", "able" to "", "able" to "e", "ities" to "ity", "ness" to "", "ally" to "",
            "ings" to "", "ings" to "e", "ing" to "", "ing" to "e", "ers" to "", "ers" to "e", "ies" to "y", "ied" to "y",
            "ed" to "", "ed" to "e", "er" to "", "er" to "e", "es" to "", "ly" to "", "s" to "",
        )

        /** `-ize` and `-yze` and the endings made from them, which are spelled `-ise` and `-yse` alike. */
        private val ENDINGS = Regex("""[iy]z(e|es|ed|ing|er|ers|ation|ations|able)$""")

        /** [word] as it is kept and looked up: lower case, no possessive, `-ize` and `-yze` as `-ise` and `-yse`, curly apostrophes straight. */
        fun normal(word: String): String {
            var w = word.lowercase().replace('’', '\'')
            if (w.endsWith("'s")) w = w.dropLast(2)
            return ENDINGS.replace(w) { it.value.replace('z', 's') }
        }
    }
}

/**
 * The lines of the word list [name] (`technical-words.txt`, `vendor/cspell-words.txt.gz`, `vendor/typos.txt.gz`): on the
 * JVM from the jar, unpacked; in a native program or a page as it gave them ([useSpellLists]), else none.
 */
internal expect fun spellList(name: String): List<String>

