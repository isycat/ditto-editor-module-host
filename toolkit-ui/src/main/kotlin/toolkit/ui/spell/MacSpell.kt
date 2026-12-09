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
        // In the checker's language, the person's: with no orthography the checker guesses the language of each string,
        // and one short word may read as another language's.
        val results = Objc.obj(
            checker, "checkString:range:types:options:inSpellDocumentWithTag:orthography:wordCount:",
            id(text), long(0), long(length), long(SPELLING), id(0), long(0), id(orthography()), id(0),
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

    /** The writing of the checker's language (`NSOrthography defaultOrthographyForLanguage:`), on AppKit's thread. */
    private fun orthography(): Long {
        val language = Objc.obj(checker, "language")
        return if (language == 0L) 0L else Objc.obj(Objc.cls("NSOrthography", "Foundation"), "defaultOrthographyForLanguage:", id(language))
    }

    /** Runs [work] on AppKit's thread in an autorelease pool, and waits for what it gives. */
    private fun <T> onMain(work: () -> T): T {
        val done = CompletableFuture<T>()
        Objc.onMain { done.complete(runCatching(work).getOrElse { done.completeExceptionally(it); return@onMain }) }
        return done.get(10, java.util.concurrent.TimeUnit.SECONDS)
    }

    companion object {
        private const val SPELLING = 1L shl 1

        /** The system's checker, loading AppKit first, or null where it is not there. */
        fun open(): MacChecker? {
            val shared = Objc.cls("NSSpellChecker", "AppKit").let { Objc.obj(it, "sharedSpellChecker") }
            return if (shared == 0L) null else MacChecker(shared)
        }
    }
}
