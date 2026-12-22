package toolkit.ui.spell

import org.junit.Assume
import org.lwjgl.system.Platform
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The Windows Spell Checking API through COM. Runs on Windows alone (it is skipped elsewhere), in the person's own
 * language: English words are used, which an English locale checks; a machine set to another language that has no
 * English checker installed skips it. It never adds a word, which would go into the user's own dictionary.
 */
class WindowsSpellTest {
    @Test
    fun theGuidsLieInMemoryAsWindowsWritesThem() {
        assertContentEquals(
            byteArrayOf(0x53, 0x66, 0xB3.toByte(), 0x7A, 0x96.toByte(), 0x17, 0x4B, 0x48, 0xBD.toByte(), 0xFA.toByte(), 0xE7.toByte(), 0x4F, 0x1D, 0xB7.toByte(), 0xC1.toByte(), 0xDC.toByte()),
            WindowsChecker.CLSID_SPELL_CHECKER_FACTORY,
        )
    }

    @Test
    fun theSystemsCheckerFindsMisspellingsAndSuggestsOnWindows() {
        Assume.assumeTrue("Windows", Platform.get() == Platform.WINDOWS)
        val checker = WindowsChecker.open()
        // CI's Windows runner has one: there a skip would leave this never run unnoticed.
        if (System.getenv("GITHUB_ACTIONS") == "true") assertNotNull(checker, "CI's Windows has a spell checker")
        Assume.assumeTrue("a language with a checker is installed", checker != null)
        checker!!
        assertEquals("Windows Spell Checking", checker.name)
        assertFalse(checker.misspelled("cat"), "cat is spelled rightly")
        assertTrue(checker.misspelled("teh"), "teh is not")
        assertTrue(checker.suggestions("teh").any { it.equals("the", ignoreCase = true) }, "suggestions: ${checker.suggestions("teh")}")
        assertNotNull(SystemSpell.find(), "the system's checker is found as the editor finds it")
        // Another thread asks as well: it joins COM itself.
        var other = false
        Thread { other = checker.misspelled("wrng") }.also { it.start() }.join()
        assertTrue(other)
    }

    @Test
    fun eachComMethodTakesTheArgumentsSpellcheckHDeclares() {
        // Counted from spellcheck.h and objidl.h, the parameters after `this`.
        val declared = mapOf(
            ComMethod.IS_SUPPORTED to 2, ComMethod.CREATE_SPELL_CHECKER to 2, ComMethod.CHECK to 2, ComMethod.SUGGEST to 2,
            ComMethod.ADD to 1, ComMethod.NEXT_ERROR to 1, ComMethod.NEXT_STRING to 3,
        )
        assertEquals(ComMethod.entries.toSet(), declared.keys, "every method is listed")
        for ((method, count) in declared) {
            assertEquals(count, method.parameters.size, method.name)
            assertEquals(count + 1, method.shape.size, "${method.name}: the native call takes the object too")
            val arguments = LongArray(count) { it + 10L }
            assertEquals(listOf(7L) + arguments.toList(), method.arguments(7L, arguments).toList(), method.name)
            // One argument too few, or one too many, fails here, as it did on the local machine in the native call.
            assertFailsWith<IllegalArgumentException> { method.arguments(7L, LongArray(count + 1)) }
            assertFailsWith<IllegalArgumentException> { method.arguments(7L, LongArray(count - 1)) }
        }
        // The slots: IUnknown has three, each interface's own follow.
        assertEquals(listOf(4, 5), listOf(ComMethod.IS_SUPPORTED.slot, ComMethod.CREATE_SPELL_CHECKER.slot))
        assertEquals(listOf(4, 5, 6), listOf(ComMethod.CHECK.slot, ComMethod.SUGGEST.slot, ComMethod.ADD.slot))
        assertEquals(listOf(3, 3), listOf(ComMethod.NEXT_ERROR.slot, ComMethod.NEXT_STRING.slot))
    }
}
