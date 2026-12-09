package toolkit.ui.spell

import org.lwjgl.system.MemoryUtil
import toolkit.ui.host.Objc
import toolkit.ui.host.Objc.id
import toolkit.ui.host.Objc.long
import java.util.concurrent.CompletableFuture

/**
 * macOS' NSSpellChecker: the checker every Mac program uses, in the person's language, whose learned words (`learnWord:`)
 * every program of theirs shares. Sent as Objective-C messages ([Objc]) on the main thread, where AppKit wants them. The
 * NSRange arguments go as the two integers they are (a 16-byte structure of integers passes in the same two registers on
 * both of macOS' processors), and no call here returns a structure, which [Objc] does not return.
 */
internal class MacChecker private constructor(private val checker: Long) : SpellChecker {
    override val name = "NSSpellChecker"

    override fun misspelled(word: String): Boolean = onMain {
        val text = Objc.string(word)
        val length = Objc.integer(text, "length")
        // The checking types asked for are spelling alone (NSTextCheckingTypeSpelling, 1 << 1): any result is a misspelling.
        val results = Objc.obj(
            checker, "checkString:range:types:options:inSpellDocumentWithTag:orthography:wordCount:",
            id(text), long(0), long(length), long(SPELLING), id(0), long(0), id(0), id(0),
        )
        results != 0L && Objc.integer(results, "count") > 0L
    }

    override fun suggestions(word: String, limit: Int): List<String> = onMain {
        val text = Objc.string(word)
        val guesses = Objc.obj(checker, "guessesForWordRange:inString:language:inSpellDocumentWithTag:", long(0), long(Objc.integer(text, "length")), id(text), id(0), long(0))
        if (guesses == 0L) return@onMain emptyList()
        (0 until minOf(Objc.integer(guesses, "count"), limit.toLong()).toInt()).mapNotNull { index ->
            Objc.obj(guesses, "objectAtIndex:", long(index.toLong())).takeIf { it != 0L }
                ?.let { Objc.obj(it, "UTF8String") }?.takeIf { it != 0L }?.let(MemoryUtil::memUTF8)
        }
    }

    override fun addToDictionary(word: String) {
        onMain { Objc.call(checker, "learnWord:", id(Objc.string(word))) }
    }

    /** The checker's language, as its code (`en`, `en_GB`). */
    fun language(): String = onMain { Objc.obj(checker, "language").takeIf { it != 0L }?.let { Objc.obj(it, "UTF8String") }?.takeIf { it != 0L }?.let(MemoryUtil::memUTF8).orEmpty() }

    /** Runs [work] on AppKit's thread in an autorelease pool, and waits for what it gives. */
    internal fun <T> onMain(work: () -> T): T {
        val done = CompletableFuture<T>()
        Objc.onMain { done.complete(runCatching(work).getOrElse { done.completeExceptionally(it); return@onMain }) }
        return done.get(10, java.util.concurrent.TimeUnit.SECONDS)
    }

    companion object {
        private const val SPELLING = 1L shl 1

        /** A word no language has, which an answering checker finds misspelled. */
        private const val NO_WORD = "qzxwvkjq"

        /** How long the spelling server is given to start answering. */
        private const val ANSWERS_WITHIN_MS = 15_000L

        /**
         * The system's checker, loading AppKit first, once it answers; null where it is not there or never answers.
         * Its server (AppleSpell) starts on the first request, and a request it is not ready for times out and comes
         * back with no misspellings ("NSSpellServer dataFromCheckingString timed out"): until the server answers,
         * every word would pass.
         */
        fun open(): MacChecker? {
            val shared = Objc.cls("NSSpellChecker", "AppKit").let { Objc.obj(it, "sharedSpellChecker") }
            if (shared == 0L) return null
            val checker = MacChecker(shared)
            // One word at a time is checked in the person's language: guessed from one word, the language may be any
            // that has it ("teh" passed on a CI Mac whose language is English). A program's own setting, not the person's.
            checker.onMain { Objc.call(shared, "setAutomaticallyIdentifiesLanguages:", long(0)) }
            val until = System.nanoTime() + ANSWERS_WITHIN_MS * 1_000_000
            while (!checker.misspelled(NO_WORD)) {
                if (System.nanoTime() > until) return null
                Thread.sleep(100)
            }
            return checker
        }
    }
}
