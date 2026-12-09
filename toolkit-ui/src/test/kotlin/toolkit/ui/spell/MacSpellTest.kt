package toolkit.ui.spell

import org.junit.Assume
import org.lwjgl.system.Platform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * macOS' NSSpellChecker through Objective-C messages. Runs on a Mac alone (skipped elsewhere; no machine that runs the
 * tests is a Mac yet, so this backend stays unverified until one does). English words are used; it never learns a word,
 * which would go into the user's own dictionary.
 */
class MacSpellTest {
    @Test
    fun theSystemsCheckerFindsMisspellingsAndSuggestsOnMacOs() {
        Assume.assumeTrue("macOS", Platform.get() == Platform.MACOSX)
        val checker = MacChecker.open()
        assertNotNull(checker, "NSSpellChecker is there")
        assertEquals("NSSpellChecker", checker.name)
        assertFalse(checker.misspelled("cat"), "cat is spelled rightly")
        assertTrue(checker.misspelled("teh"), "teh is not (the checker's language: ${checker.language()})")
        assertTrue(checker.suggestions("teh").any { it.equals("the", ignoreCase = true) }, "suggestions: ${checker.suggestions("teh")}")
        assertEquals("NSSpellChecker", SpellChecking.systemChecker()?.name, "the system's checker is found as the editor finds it")
        // Asked from another thread, it goes to AppKit's thread itself.
        var other = false
        Thread { other = checker.misspelled("wrnog") }.also { it.start() }.join()
        assertTrue(other)
    }
}
