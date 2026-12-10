package toolkit.ui.spell

/**
 * The words of a text that a spell checker is asked about. Prose is read as every editor reads it: a word is letters
 * with inner apostrophes (`don't`); what is not a word to spell is left out: anything with a digit, a link or address
 * (`https://…`, `a@b.c`), a path, a file's name (`run.ps1`), an option (`-Pkey=value`), a single letter, an ALL-CAPS acronym and the parts of `camelCase` and `snake_case`
 * names, each read as its own words.
 */
object SpellWords {
    /** The words in [ranges] of [text], in order; [ranges] is the whole text where not given. */
    fun find(text: CharSequence, ranges: List<IntRange> = listOf(0 until text.length)): List<SpellWord> = find(text, ranges, single = false)

    /** [find]'s words, and with [single] also one-letter words ("a", "I"), which only a repeat marks ([SpellSession.check]). */
    internal fun find(text: CharSequence, ranges: List<IntRange>, single: Boolean): List<SpellWord> {
        val found = ArrayList<SpellWord>()
        for (range in ranges) scan(text, range.first, (range.last + 1).coerceAtMost(text.length), found, single)
        return found
    }

    private fun scan(text: CharSequence, from: Int, to: Int, into: MutableList<SpellWord>, single: Boolean) {
        var at = from
        while (at < to) {
            // A token runs over letters, digits, apostrophes, underscores and the characters links and paths hold.
            if (!isTokenChar(text[at])) {
                at++
                continue
            }
            var end = at
            while (end < to && isTokenChar(text[end])) end++
            addToken(text, at, end, into, single)
            at = end
        }
    }

    private fun isTokenChar(c: Char): Boolean = c.isLetterOrDigit() || c == '\'' || c == '’' || c == '_' || c == '/' || c == '\\' || c == '.' || c == ':' || c == '@' || c == '#' || c == '%' || c == '-' || c == '?' || c == '=' || c == '&' || c == '~'

    private fun addToken(text: CharSequence, from: Int, to: Int, into: MutableList<SpellWord>, single: Boolean) {
        val token = text.substring(from, to)
        // Links, addresses and paths are not words.
        if (token.contains("://") || token.contains('@') || token.contains('/') || token.contains('\\') || token.startsWith("www.")) return
        // Nor are a command line's options and settings (`-Pditto.native.targets=all`), or a file's name (`evalall.ps1`).
        if (token.contains('=') || FILE_NAME.matches(token.trimEnd('.', ':', '?'))) return
        // A dot, colon or hyphen between letters ends a word; one after a word is punctuation.
        var start = from
        var i = from
        while (i <= to) {
            val boundary = i == to || !(text[i].isLetter() || text[i] == '\'' || text[i] == '’' || text[i].isDigit() || text[i] == '_')
            if (boundary) {
                if (i > start) addWord(text, start, i, into, single)
                start = i + 1
            }
            i++
        }
    }

    private fun addWord(text: CharSequence, from: Int, to: Int, into: MutableList<SpellWord>, single: Boolean) {
        // Quotes at an end are not part of the word.
        var a = from
        var b = to
        while (a < b && (text[a] == '\'' || text[a] == '’')) a++
        while (b > a && (text[b - 1] == '\'' || text[b - 1] == '’')) b--
        val word = text.substring(a, b)
        if (word.length == 1) {
            if (single && word[0].isLetter()) into += SpellWord(word, a until b)
            return
        }
        if (word.any { it.isDigit() }) return
        // snake_case: each part a word.
        if ('_' in word) {
            var part = a
            for (i in a..b) {
                if (i == b || text[i] == '_') {
                    if (i > part) addWord(text, part, i, into, single)
                    part = i + 1
                }
            }
            return
        }
        // An acronym, its possessive too (`LOD's`).
        if (word.removeSuffix("'s").removeSuffix("’s").all { !it.isLowerCase() }) return
        // camelCase and PascalCase: each part a word; a part that is a lone capital run (HTTPServer → HTTP, Server) is split before the last capital.
        val parts = camelParts(word)
        var offset = a
        for (part in parts) {
            if (part.length >= 2 && part.any { it.isLowerCase() }) into += SpellWord(part, offset until offset + part.length)
            offset += part.length
        }
    }

    /** A file's name: a name, a dot, and an extension of up to five lower-case letters or digits (`run.ps1`, `notes.md`). */
    private val FILE_NAME = Regex("""[\w-]+(\.[\w-]+)*\.[a-z0-9]{1,5}""")

    private fun camelParts(word: String): List<String> {
        val parts = ArrayList<String>()
        var start = 0
        for (i in 1 until word.length) {
            val before = word[i - 1]
            val here = word[i]
            val next = word.getOrNull(i + 1)
            val split = (before.isLowerCase() && here.isUpperCase()) ||
                (before.isUpperCase() && here.isUpperCase() && next != null && next.isLowerCase())
            if (split) {
                parts += word.substring(start, i)
                start = i
            }
        }
        parts += word.substring(start)
        return parts
    }
}
