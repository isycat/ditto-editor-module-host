package toolkit.ui.spell

import kotlinx.coroutines.runBlocking
import org.junit.Assume
import toolkit.files.FilePath
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LibrarySpellTest {
    private val resources = Path.of(System.getProperty("user.dir")).resolve("src/test/resources/spell")

    @Test
    fun theLocaleNamesTheLanguageAndTheUsersWordsLiveBesideTheirConfig() {
        assertEquals("en_GB", LibrarySpell.languageOf(mapOf("LANG" to "en_GB.UTF-8")))
        assertEquals("de_DE", LibrarySpell.languageOf(mapOf("LC_ALL" to "de_DE@euro", "LANG" to "en_US.UTF-8")))
        assertEquals("en_US", LibrarySpell.languageOf(mapOf("LANG" to "C")))
        // The desktop's own personal dictionaries: Enchant's (GNOME, GTK), and KDE Sonnet's, which a word goes to under KDE.
        val gnome = DesktopDictionary(mapOf("HOME" to "/home/a", "XDG_CURRENT_DESKTOP" to "GNOME"), "en_GB")
        assertEquals(FilePath.of("/home/a/.config/enchant/en_GB.dic"), gnome.added)
        assertEquals(FilePath.of("/x/enchant/en_GB.dic"), DesktopDictionary(mapOf("HOME" to "/home/a", "XDG_CONFIG_HOME" to "/x"), "en_GB").added)
        assertEquals(FilePath.of("/home/a/.hunspell_en_GB"), DesktopDictionary(mapOf("HOME" to "/home/a", "XDG_CURRENT_DESKTOP" to "KDE"), "en_GB").added)
    }

    @Test
    fun everyDesktopDictionaryIsReadAndAWordGoesToTheDesktopsOwn() {
        val home = Files.createTempDirectory("sample-home")
        Files.createDirectories(home.resolve(".config/enchant"))
        Files.writeString(home.resolve(".config/enchant/en_GB.dic"), "gnomeword\n")
        Files.writeString(home.resolve(".hunspell_en_GB"), "kdeword\naffixed/S\n*removed\n")
        Files.createDirectories(home.resolve(".config/KDE"))
        Files.writeString(home.resolve(".config/KDE/Sonnet.conf"), "[General]\nignore_en_GB=ignoredone, ignoredtwo\nignore_de_DE=nicht\n")
        val kde = DesktopDictionary(mapOf("HOME" to home.toString(), "XDG_CURRENT_DESKTOP" to "KDE"), "en_GB")
        assertEquals(setOf("gnomeword", "kdeword", "affixed", "ignoredone", "ignoredtwo"), runBlocking { kde.words() })
        kde.add("quux")
        assertEquals(listOf("kdeword", "affixed/S", "*removed", "quux"), Files.readAllLines(home.resolve(".hunspell_en_GB")))
        val gnome = DesktopDictionary(mapOf("HOME" to home.toString(), "XDG_CURRENT_DESKTOP" to "ubuntu:GNOME"), "en_GB")
        gnome.add("frob")
        assertEquals(listOf("gnomeword", "frob"), Files.readAllLines(home.resolve(".config/enchant/en_GB.dic")))
    }

    /** Needs Hunspell installed, as a Linux desktop has; a machine without it skips this. */
    @Test
    fun hunspellFindsMisspellingsSuggestsAndKeepsTheWordsAddedBetweenRuns() {
        val home = Files.createTempDirectory("sample-spell")
        val personal = DesktopDictionary(mapOf("HOME" to home.toString()), "en_TEST")
        val checker = HunspellChecker.open("en_TEST", listOf(resources), personal)
        Assume.assumeTrue("Hunspell installed", checker != null)
        checker!!
        assertEquals("Hunspell", checker.name)
        assertFalse(checker.misspelled("cat"))
        assertTrue(checker.misspelled("teh"))
        assertTrue("the" in checker.suggestions("teh"), "suggestions: ${checker.suggestions("teh")}")
        assertTrue(checker.misspelled("quux"))
        checker.addToDictionary("quux")
        assertFalse(checker.misspelled("quux"))
        // A later run reads the file the addition went to.
        val again = HunspellChecker.open("en_TEST", listOf(resources), personal)!!
        assertFalse(again.misspelled("quux"))
        assertEquals(listOf("quux"), Files.readAllLines(Path.of(personal.enchant.text)))
    }

    /** Needs Enchant with an English dictionary, as a GNOME desktop has; a machine without it skips this. Never adds a word. */
    @Test
    fun enchantFindsMisspellingsAndSuggests() {
        val checker = EnchantChecker.open("en_GB") ?: EnchantChecker.open("en_US")
        Assume.assumeTrue("Enchant installed with an English dictionary", checker != null)
        checker!!
        assertEquals("Enchant", checker.name)
        assertFalse(checker.misspelled("cat"))
        assertTrue(checker.misspelled("teh"))
        assertTrue(checker.suggestions("teh").any { it.equals("the", ignoreCase = true) }, "suggestions: ${checker.suggestions("teh")}")
        assertTrue(LibrarySpell.find(mapOf("LANG" to "en_GB.UTF-8"))?.name == "Enchant", "Enchant is found before Hunspell")
        // A word KDE's Sonnet has is right through Enchant too.
        val home = Files.createTempDirectory("sample-kde")
        Files.writeString(home.resolve(".hunspell_en_GB"), "kdeword\n")
        val withKde = EnchantChecker.open("en_GB", DesktopDictionary(mapOf("HOME" to home.toString(), "XDG_CURRENT_DESKTOP" to "KDE"), "en_GB"))
        if (withKde != null) assertFalse(withKde.misspelled("kdeword"))
        assertTrue(checker.misspelled("kdeword"))
    }

    @Test
    fun withNoDictionaryOrNoLibraryThereIsNoChecker() {
        assertNull(HunspellChecker.open("xx_NONE", listOf(Path.of("/nonexistent")), null))
    }
}
