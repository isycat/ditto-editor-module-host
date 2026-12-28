package toolkit.appshell.keys

import toolkit.text.Catalog
import toolkit.text.English
import toolkit.text.Languages
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The German the host ships for its keys names them as a German keyboard does: each message is found by its English. */
class ShippedKeyLabelsTest {
    @AfterTest
    fun english() {
        Languages.current = English
    }

    @Test
    fun deleteAndEscapeAreWrittenShortAndKeptInFullInTheFile() {
        assertEquals("Shift+Del", KeyChord(KeyCodes.DELETE, shift = true).text(mac = false))
        assertEquals("Esc", KeyChord(KeyCodes.ESCAPE).text(mac = false))
        assertEquals("Shift+Delete", KeyChord(KeyCodes.DELETE, shift = true).toString())
    }

    @Test
    fun theShippedGermanNamesTheKeysOfAChord() {
        val file = checkNotNull(javaClass.classLoader.getResource("toolkit/text/de.ftl")).readText()
        Languages.current = Catalog.of("de", listOf(file)) { _, problem -> error(problem) }
        assertEquals("Strg+Umschalt+Leertaste", KeyChord(KeyCodes.SPACE, control = true, shift = true).text(mac = false))
        assertEquals("Befehl+Wahl+Entf", KeyChord(KeyCodes.DELETE, control = true, alt = true).text(mac = true))
        assertEquals("Strg+Entf", KeyChord(KeyCodes.DELETE, control = true).text(mac = false))
        assertEquals("Esc", KeyChord(KeyCodes.ESCAPE).text(mac = false))
        assertEquals("Bild auf", KeyChord(KeyCodes.PAGE_UP).text(mac = false))
        assertEquals("Doppelt Umschalt", KeyChord.doubleTap(KeyCodes.SHIFT).text(mac = false))
    }
}
