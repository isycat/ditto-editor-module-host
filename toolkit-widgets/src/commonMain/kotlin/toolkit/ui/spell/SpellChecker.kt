package toolkit.ui.spell

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * A system's spell checker, behind one interface with one implementation per system (the Windows Spell Checking API,
 * macOS' NSSpellChecker, Enchant or Hunspell on Linux, the browser's checker on the web). Every call may wait on the
 * system, so none is made on a frame thread ([SpellSession] does the checking away from it).
 */
interface SpellChecker {
    /** Which checker this is, as the editor says it: `Windows Spell Checking`, `NSSpellChecker`, `Enchant`, `Hunspell`. */
    val name: String

    /** Whether [word], one word as [SpellWords] finds it, is spelled wrongly in the person's language. */
    fun misspelled(word: String): Boolean

    /** What [word] may have been meant to be, best first, at most [limit]. */
    fun suggestions(word: String, limit: Int = 8): List<String>

    /** Adds [word] to the system's own user dictionary, as every program of the person's then knows it. */
    fun addToDictionary(word: String)
}

/**
 * The checking of one program run: [checker]'s answers kept so a word is asked of the system once, the words the person
 * chose to ignore (for this run, as every editor offers) and the words added. Asks nothing of a frame thread; a word not
 * yet known is read as spelled rightly until [check] has asked.
 *
 * In front of the system's checker, the words a technical text is right to hold that no system dictionary knows:
 * - abbreviations: words of fewer than three letters, and words with no vowel (`gltf`, `fbx`, `px`, `sfx`);
 * - names: a capitalised word that does not start a sentence or stand in a heading (`Unreal`, `Skia`, `Mixamo`);
 * - [lexicon]: technical vocabulary and the project's own words, in their forms ([SpellLexicon]);
 * - words made of known ones: a prefix on a word of five letters or more (`prefiltered`, `unwelded`, `multiband`), and
 *   two words run together where one is the trade's or the project's (`texelpass`).
 * A possessive is checked as its word (`Unreal's`). A word typos-dict knows as a misspelling is never let through by
 * any of these; it, and everything else, is the system's to say.
 */
class SpellSession(private val checker: SpellChecker, val lexicon: SpellLexicon = SpellLexicon()) {
    /** The checker's name, as Preferences says it. */
    val checkerName: String get() = checker.name

    /** Guards [known], [asked] and [ignored], which views' checks away from the frame threads read and write together. */
    private val lock = SynchronizedObject()
    private val known = HashMap<String, Boolean>()
    private val asked = HashMap<String, Boolean>()
    private val ignored = HashSet<String>()

    /**
     * Bumps with each change of what is misspelled (an ignore, an addition, the project's words read), so views read
     * the words again. Compose state, so a view that reads it (a `snapshotFlow`, a composition) is told when it changes:
     * a plain field was not, and the underlines of a word just added stayed until the text was next edited. Set from
     * whatever thread reads the project's words.
     */
    var revision: Int by toolkit.text.processStateOf(0)
        private set

    /**
     * The words of [text] that are misspelled, as ranges of it, and each word written twice running ([repeats]), as
     * Windows' own checker marks it ("the the"), on every system. Asks the system, so not on a frame thread.
     */
    fun check(text: CharSequence, ranges: List<IntRange> = listOf(0 until text.length)): List<SpellWord> {
        // One-letter words too, which only a repeat marks ("a a").
        val words = SpellWords.find(text, ranges, single = true)
        val marked = ArrayList<SpellWord>()
        for ((i, word) in words.withIndex()) {
            if (word.text.length > 1 && (lexicon.isTypo(word.text) || !isName(text, word)) && isMisspelled(word.text)) marked += word
            else if (i > 0 && repeats(text, words[i - 1], word)) marked += word
        }
        return marked
    }

    /** Whether [word] is misspelled by what is known of it: ignored and added words are not, a word not yet asked is not. */
    fun isMisspelledKnown(word: String): Boolean = synchronized(lock) { word.lowercase() !in ignored && known[word] == true }

    /** The words [words] the project's code is made of ([ProjectWords]) are right from now on. */
    fun addProjectWords(words: Collection<String>) {
        lexicon.addProject(words)
        synchronized(lock) {
            generation++
            known.clear()
        }
        changed()
    }

    /** Bumps as what is known changes, so an answer worked out before it is not kept after. */
    @kotlin.concurrent.Volatile
    private var generation = 0

    private fun isMisspelled(word: String): Boolean {
        val before = synchronized(lock) {
            if (word.lowercase() in ignored) return false
            known[word]?.let { return it }
            generation
        }
        val answer = wrong(word)
        synchronized(lock) { if (generation == before) known[word] = answer }
        return answer
    }

    private fun changed() {
        // Each change a number of its own, whichever threads make them: two at once are never taken for one.
        revision = synchronized(lock) { ++generation }
    }

    /** What is said of [word] with no regard to where it stands. */
    private fun wrong(word: String): Boolean {
        val w = word.replace('’', '\'').let { if (it.endsWith("'s") || it.endsWith("'S")) it.dropLast(2) else it }
        if (abbreviation(w)) return false
        // A misspelling known to be one (`untill`, `supercede`, `Teh`) is the system's alone to say.
        if (lexicon.isTypo(w)) return system(w)
        if (lexicon.knows(w)) return false
        if (!system(w)) return false
        val lower = w.lowercase()
        // A prefix takes a word of five letters or more, so a typo of a short word (`untill`, `supercede`) is not read as one.
        for (prefix in PREFIXES) if (lower.length - prefix.length >= 5 && lower.startsWith(prefix) && right(lower.substring(prefix.length))) return false
        // Two words of four letters or more run together, one of them the trade's or the project's (`texelpass`,
        // `swapchainimage`): two plain words run together are a typo (`everytime`, `threshhold`).
        if (lower.length >= 8) for (cut in 4..lower.length - 4) {
            val a = lower.substring(0, cut)
            val b = lower.substring(cut)
            if ((lexicon.knowsOwn(a) || lexicon.knowsOwn(b)) && right(a) && right(b)) return false
        }
        return true
    }

    /** Whether a part of a word is a word: an abbreviation, known, or right by the system. */
    private fun right(part: String): Boolean = part.length >= 3 && (lexicon.knows(part) || !system(part))

    /** Whether the system says [word] is misspelled, asked once. */
    private fun system(word: String): Boolean {
        synchronized(lock) { asked[word] }?.let { return it }
        // Asked outside the lock: the system may take its time, and two asking the same word at once get the same answer.
        val answer = checker.misspelled(word)
        synchronized(lock) { asked[word] = answer }
        return answer
    }

    fun suggestions(word: String, limit: Int = 8): List<String> = checker.suggestions(word, limit)

    /** Stops marking [word] for this run. */
    fun ignore(word: String) {
        synchronized(lock) { ignored += word.lowercase() }
        changed()
    }

    /** Adds [word] to the system's user dictionary, and stops marking it. */
    fun addToDictionary(word: String) {
        checker.addToDictionary(word)
        synchronized(lock) {
            known.keys.removeAll { it.equals(word, ignoreCase = true) }
            asked.keys.removeAll { it.equals(word, ignoreCase = true) }
            ignored += word.lowercase()
        }
        changed()
    }

    /**
     * Whether [word], a word [check] marked in [text], is marked as the word before it written again, which deleting
     * fixes, rather than as misspelled.
     */
    fun repeats(text: CharSequence, word: SpellWord): Boolean =
        SpellWords.find(text, listOf(0 until minOf(text.length, word.range.last + 1)), single = true).let { words ->
            val at = words.indexOfFirst { it.range == word.range }
            at > 0 && repeats(text, words[at - 1], word)
        }

    companion object {
        /**
         * Whether [word] repeats [before], the word ahead of it: the same letters in any case, with only spaces or tabs
         * between them, as Windows marks a repeated word; only a word that is never doubled in a right sentence
         * ([NEVER_DOUBLED]). Others are, in technical text most of all: "what it calls calls", "Shift Shift" (a key
         * pressed twice), "Ctrl Ctrl+Up".
         */
        internal fun repeats(text: CharSequence, before: SpellWord, word: SpellWord): Boolean {
            if (!word.text.equals(before.text, ignoreCase = true) || word.text.lowercase() !in NEVER_DOUBLED) return false
            val gap = before.range.last + 1 until word.range.first
            return !gap.isEmpty() && gap.all { text[it] == ' ' || text[it] == '\t' }
        }

        /**
         * The words a sentence never has twice running, whose doubling is a slip ("the the"): articles, prepositions,
         * conjunctions, pronouns and auxiliaries. Not those a right sentence doubles: "that that", "had had", "is is"
         * ("what it is is"), "do do", "her her".
         */
        private val NEVER_DOUBLED = setOf(
            "a", "an", "the", "this", "these", "those", "my", "your", "its", "our", "their",
            "of", "to", "in", "on", "at", "by", "for", "with", "from", "into", "onto", "as", "about",
            "and", "or", "but", "nor", "if", "so", "than",
            "i", "you", "he", "she", "it", "we", "they", "me", "him", "us", "them",
            "are", "was", "were", "be", "been", "will", "would", "can", "could", "should", "may", "might", "must",
            "does", "did", "has", "have", "not",
        )

        /** The vowels a word of prose holds one of at least, in the Latin scripts the checkers read. */
        const val VOWELS = "aeiouyàáâäãåèéêëìíîïòóôöõùúûüý"

        /** Prefixes a known word takes and stays a word, as a technical text writes them closed up. */
        private val PREFIXES = listOf(
            "un", "re", "de", "pre", "non", "sub", "multi", "super", "inter", "over", "under", "semi", "mid", "auto", "micro",
            "mega", "giga", "hyper", "ultra", "post", "cross", "tri", "mis", "out", "down", "dis", "anti", "counter", "meta",
            "mini", "poly", "mono", "omni", "pseudo", "quasi", "self", "intra", "extra", "trans",
        )

        /** A word too short, or with no vowel, to be prose: an abbreviation or a unit (`ms`, `px`, `gltf`, `fbx`). */
        fun abbreviation(word: String): Boolean = word.length < 3 || word.none { it.lowercaseChar() in VOWELS }

        /**
         * Whether [word] in [text] is a name: capitalised and not starting a sentence. A sentence starts at the text's
         * start, after a blank line, after `.`, `!` or `?`, and at a line that a list, heading or quote marker opens or
         * that follows a line ending a sentence; marks before a word (`**`, `(`, a quote) are passed over.
         */
        fun isName(text: CharSequence, word: SpellWord): Boolean {
            val w = word.text
            if (!w[0].isUpperCase() || w.drop(1).none { it.isLowerCase() }) return false
            return !startsSentence(text, word.range.first) && !inHeading(text, word.range.first)
        }

        /** Whether [at] is on a Markdown heading's line, whose words are capitalised as a title is, so each is checked. */
        internal fun inHeading(text: CharSequence, at: Int): Boolean {
            var start = at
            while (start > 0 && text[start - 1] != '\n') start--
            while (start < at && text[start] == ' ') start++
            return start < at && text[start] == '#'
        }

        internal fun startsSentence(text: CharSequence, at: Int): Boolean {
            var i = at - 1
            var marker = false
            while (i >= 0) {
                val c = text[i]
                when {
                    c == '\n' -> {
                        // At a line's start: a marker opens a new item; else the line before says (blank, or a sentence ended).
                        if (marker) return true
                        var j = i - 1
                        while (j >= 0 && text[j] != '\n' && text[j].isWhitespace()) j--
                        if (j < 0 || text[j] == '\n') return true
                        i = j
                        continue
                    }
                    c.isWhitespace() || c in "*_`([{\"'\u2018\u201C" -> {}
                    c in "-+#>|/" -> marker = true
                    c.isDigit() && marker -> {}
                    else -> return c in ".!?"
                }
                i--
            }
            return true
        }
    }
}

/** A word of a text: [text], at [range] of it. */
data class SpellWord(val text: String, val range: IntRange)
