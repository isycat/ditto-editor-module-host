package toolkit.ui

/**
 * What quick search looks through, made ready once for every letter typed ([search]): the titles of [all] that can run,
 * in lower case, one after another in a single array. Looking through those of a project with tens of thousands of
 * things takes a small part of a frame, where reading each as a text of its own took several (EDITOR-39).
 */
internal class SearchIndex(all: List<SearchResult>) {
    private val candidates = all.filter { it.enabled }

    /** The titles in lower case; candidate i's from [starts] at i up to [starts] at i + 1. */
    private var letters = CharArray(candidates.sumOf { it.title.length })
    private val starts = IntArray(candidates.size + 1)

    init {
        var end = 0
        for ((i, candidate) in candidates.withIndex()) {
            end = addLowered(candidate.title, end)
            starts[i + 1] = end
        }
    }

    /** Writes [title] in lower case at [at], and returns where it ends. */
    private fun addLowered(title: String, at: Int): Int {
        val end = copy(title, at)
        for (i in at until end) {
            val c = letters[i]
            // Of other letters some become two, or go by those round them.
            if (c.code >= 128) return copy(title.lowercase(), at)
            if (c in 'A'..'Z') letters[i] = c + ('a' - 'A')
        }
        return end
    }

    /** Writes [text] at [at], and returns where it ends. */
    private fun copy(text: String, at: Int): Int {
        val end = at + text.length
        if (end > letters.size) letters = letters.copyOf(maxOf(letters.size * 2, end))
        text.toCharArray(letters, at)
        return end
    }

    /** The candidates matching [query], at most [limit], in the order [toolkit.ui.search] says. */
    fun search(query: String, limit: Int): List<SearchResult> {
        require(limit >= 0) { "at most $limit results" }
        if (query.isBlank()) return candidates.filter { it.kind == SearchKind.COMMAND }.sortedBy { if (!it.leads) 2 else if (it.local) 0 else 1 }.take(limit)
        val sought = Sought(query)
        val best = Best(minOf(limit, candidates.size))
        for (i in candidates.indices) {
            val score = sought.score(letters, starts[i], starts[i + 1])
            if (score == NONE) continue
            val candidate = candidates[i]
            best.offer(rank(if (candidate.local) score + LOCAL else score, candidate.kind, i))
        }
        return best.inOrder().map { candidates[LAST - (it and LAST.toLong()).toInt()] }
    }

    /** One number that is higher for a better [score], then for an earlier [kind], then for a candidate [at] an earlier place. */
    private fun rank(score: Int, kind: SearchKind, at: Int): Long =
        (score.toLong() shl 32) or ((KINDS - kind.ordinal).toLong() shl PLACE_BITS) or (LAST - at).toLong()

    private companion object {
        /** What [rank] keeps for where a candidate stands, below its kind: room for 268 million of them. */
        const val PLACE_BITS = 28
        const val LAST = (1 shl PLACE_BITS) - 1

        /** Above any [SearchKind]'s place among the kinds. */
        const val KINDS = 7
    }
}

/** What [Sought.score] says of a text that does not match. */
internal const val NONE = Int.MIN_VALUE

/** A [query] made ready to be looked for in many texts. */
internal class Sought(query: String) {
    private val run = query.trim().lowercase().toCharArray()

    /** Its letters without the spaces between them. */
    private val letters = run.filterNot { it.isWhitespace() }.toCharArray()

    /** How well it matches the lower-case text in [text] from [start] until [end], as [matchScore] says; [NONE] where it does not. */
    fun score(text: CharArray, start: Int, end: Int): Int {
        // Each letter where it first follows the one before: a text without them all has no unbroken run either.
        var at = start - 1
        var first = start
        for (n in letters.indices) {
            val letter = letters[n]
            do {
                if (++at >= end) return NONE
            } while (text[at] != letter)
            if (n == 0) first = at
        }
        val length = end - start
        // A run starts no earlier than its first letter was found, and ends no earlier than its last was.
        for (from in maxOf(first, at - run.size + 1)..end - run.size) {
            if (!runsAt(text, from)) continue
            return RUN + (if (from == start) START else if (startsWord(text, start, from)) WORD else 0) - (from - start) - length
        }
        return scattered(text, start) - length
    }

    private fun runsAt(text: CharArray, from: Int): Boolean {
        for (i in run.indices) if (text[from + i] != run[i]) return false
        return true
    }

    /** What its letters score apart, each where it first follows the one before; all are there. */
    private fun scattered(text: CharArray, start: Int): Int {
        var score = 0
        var at = start - 1
        var previous = start - 2
        for (letter in letters) {
            do at++ while (text[at] != letter)
            score += when {
                at == previous + 1 -> 8
                startsWord(text, start, at) -> 6
                else -> 1
            }
            previous = at
        }
        return score
    }

    private fun startsWord(text: CharArray, start: Int, at: Int) = at == start || !text[at - 1].isLetterOrDigit()
}

/** The [most] highest of the numbers it is offered, all different. */
private class Best(private val most: Int) {
    /** A heap, the lowest kept at its top. */
    private val kept = LongArray(most)
    private var size = 0

    fun offer(number: Long) {
        if (size < most) {
            var at = size++
            while (at > 0 && kept[(at - 1) / 2] > number) {
                kept[at] = kept[(at - 1) / 2]
                at = (at - 1) / 2
            }
            kept[at] = number
        } else if (most > 0 && number > kept[0]) {
            var at = 0
            while (true) {
                var child = 2 * at + 1
                if (child >= size) break
                if (child + 1 < size && kept[child + 1] < kept[child]) child++
                if (kept[child] >= number) break
                kept[at] = kept[child]
                at = child
            }
            kept[at] = number
        }
    }

    /** Those kept, highest first. */
    fun inOrder(): List<Long> = kept.copyOf(size).apply { sort() }.asList().asReversed()
}
