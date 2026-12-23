package toolkit.ui

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Quick search finds what it always did, in the same order, however it goes through the titles (EDITOR-39). */
class QuickSearchTest {
    @Test
    fun everyQueryFindsWhatScoringEachTitleByItselfFinds() {
        val random = Random(39)
        var found = 0
        repeat(400) {
            val all = List(random.nextInt(0, 160)) { result(title(random), random) }
            val state = QuickSearchState(all)
            repeat(12) {
                val query = query(random, all)
                val expected = plainSearch(all, query, 60)
                found += expected.size
                state.type(query)
                assertSame(expected, state.results, query)
                val limit = random.nextInt(0, 200)
                assertSame(plainSearch(all, query, limit), search(all, query, limit), query)
                for (one in all.take(20)) assertEquals(plainScore(query, one.title), matchScore(query, one.title), "'$query' in '${one.title}'")
            }
        }
        assertTrue(found > 20_000, "the queries find enough to compare: $found")
    }

    @Test
    fun aWordTypedLetterByLetterAndTakenBackFindsTheSameEachTime() {
        val random = Random(40)
        val all = List(5000) { result(title(random), random) }
        val state = QuickSearchState(all)
        val word = "tree lamp 12"
        for (length in (0..word.length) + (word.length downTo 0)) {
            state.type(word.take(length))
            assertSame(plainSearch(all, word.take(length), 60), state.results, word.take(length))
        }
    }

    @Test
    fun placesSideBySideAreOneRun() {
        assertEquals(emptyList(), runsOf(emptyList()))
        assertEquals(listOf(0..0, 2..4, 7..8), runsOf(listOf(0, 2, 3, 4, 7, 8)))
    }

    private fun assertSame(expected: List<SearchResult>, actual: List<SearchResult>, query: String) {
        assertEquals(expected.size, actual.size, "how many '$query' finds")
        for (i in expected.indices) assertTrue(expected[i] === actual[i], "result $i of '$query' is '${actual[i].title}', not '${expected[i].title}'")
    }

    private fun result(title: String, random: Random) = SearchResult(
        title, "", SearchKind.entries.random(random), null, enabled = random.nextInt(10) > 0, verb = "", what = "", local = random.nextInt(6) == 0,
    ) {}

    /** A few words of few kinds, so that many titles score the same and their order is tested too. */
    private fun title(random: Random): String = List(random.nextInt(0, 4)) { WORDS.random(random) }.joinToString(SEPARATORS.random(random))

    private fun query(random: Random, all: List<SearchResult>): String {
        val from = if (all.isEmpty() || random.nextInt(4) == 0) title(random) else all.random(random).title
        return when (random.nextInt(5)) {
            0 -> from.filter { random.nextBoolean() }
            1 -> from.take(random.nextInt(0, 4))
            2 -> " " + from.drop(random.nextInt(0, 5)) + " "
            3 -> from.uppercase()
            else -> from.lowercase().replace("_", " ")
        }
    }

    /** How quick search ranked before it read the titles once: each by itself, then all sorted. */
    private fun plainSearch(all: List<SearchResult>, query: String, limit: Int): List<SearchResult> {
        val candidates = all.filter { it.enabled }
        if (query.isBlank()) return candidates.filter { it.kind == SearchKind.COMMAND }.sortedByDescending { it.local }.take(limit)
        return candidates.mapNotNull { candidate -> plainScore(query, candidate.title)?.let { candidate to it + if (candidate.local) LOCAL else 0 } }
            .sortedWith(compareByDescending<Pair<SearchResult, Int>> { it.second }.thenBy { it.first.kind.ordinal })
            .take(limit)
            .map { it.first }
    }

    private fun plainScore(query: String, text: String): Int? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return 0
        val t = text.lowercase()
        fun wordStart(i: Int) = i == 0 || !t[i - 1].isLetterOrDigit()
        val run = t.indexOf(q)
        if (run >= 0) return RUN + (if (run == 0) START else if (wordStart(run)) WORD else 0) - run - t.length
        var score = 0
        var from = 0
        var previous = -2
        for (c in q) {
            if (c.isWhitespace()) continue
            val at = t.indexOf(c, from)
            if (at < 0) return null
            score += when {
                at == previous + 1 -> 8
                wordStart(at) -> 6
                else -> 1
            }
            previous = at
            from = at + 1
        }
        return score - t.length
    }

    private companion object {
        val WORDS = listOf(
            "Tree", "tree", "Lamp", "Lamppost", "Post", "Oak", "Rock", "a", "A", "12", "7", "Tr", "eel", "İstanbul", "ΟΔΟΣ", "Straße", "Ärger", "木", "😀", "K",
        )
        val SEPARATORS = listOf(" ", "_", "", "-", "  ", "\u00a0")
    }
}
