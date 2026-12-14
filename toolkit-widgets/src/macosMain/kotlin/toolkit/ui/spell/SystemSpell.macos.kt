@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui.spell

import platform.AppKit.NSSpellChecker
import platform.Foundation.NSTextCheckingTypeSpelling
import platform.Foundation.NSMakeRange
import platform.Foundation.NSString
import platform.Foundation.NSThread
import platform.Foundation.create
import platform.Foundation.length
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_sync
import platform.posix.usleep
import kotlin.time.TimeSource

/**
 * macOS' NSSpellChecker: the checker every Mac program uses, in the person's language, whose learned words (`learnWord:`)
 * every program of theirs shares. Asked on the main thread, where AppKit wants it.
 */
private class MacChecker(private val checker: NSSpellChecker) : SpellChecker {
    override val name = "NSSpellChecker"

    override fun misspelled(word: String): Boolean = onMain {
        val length = NSString.create(string = word).length
        // Spelling alone is asked for: any result is a misspelling.
        checker.checkString(word, NSMakeRange(0u, length), NSTextCheckingTypeSpelling, null, 0, null, null).isNotEmpty()
    }

    override fun suggestions(word: String, limit: Int): List<String> = onMain {
        val length = NSString.create(string = word).length
        checker.guessesForWordRange(NSMakeRange(0u, length), word, null, 0)?.filterIsInstance<String>()?.take(limit).orEmpty()
    }

    override fun addToDictionary(word: String) {
        onMain { checker.learnWord(word) }
    }
}

/** Runs [work] on AppKit's thread, and waits for what it gives. */
private fun <T> onMain(work: () -> T): T {
    if (NSThread.isMainThread) return work()
    var result: Result<T>? = null
    dispatch_sync(dispatch_get_main_queue()) { result = runCatching(work) }
    return result!!.getOrThrow()
}

/** A word no language has, which an answering checker finds misspelled. */
private const val NO_WORD = "qzxwvkjq"

/**
 * The system's checker once it answers; null where it never does within 15 s. Its server (AppleSpell) starts on the
 * first request, and a request it is not ready for comes back with no misspellings: until the server answers, every
 * word would pass.
 */
internal actual fun systemSpellChecker(): SpellChecker? {
    val shared = onMain { NSSpellChecker.sharedSpellChecker }
    // One word at a time is checked in the person's language: guessed from one word, the language may be any that has it.
    onMain { shared.automaticallyIdentifiesLanguages = false }
    val checker = MacChecker(shared)
    val start = TimeSource.Monotonic.markNow()
    while (!checker.misspelled(NO_WORD)) {
        if (start.elapsedNow().inWholeMilliseconds > 15_000) return null
        usleep(100_000u)
    }
    return checker
}
