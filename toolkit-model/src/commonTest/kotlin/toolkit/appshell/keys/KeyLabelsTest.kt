package toolkit.appshell.keys

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import toolkit.text.Catalog
import toolkit.text.English
import toolkit.text.Languages
import toolkit.text.messageId

/** A chord reads with its keys as a keyboard of the language in use labels them; files keep it in English. */
class KeyLabelsTest {
    @AfterTest
    fun english() {
        Languages.current = English
    }

    private val german = Catalog.of(
        "de",
        listOf(
            """
            ${messageId("Ctrl", "a key")} = Strg
            ${messageId("Shift", "a key")} = Umschalt
            ${messageId("Space", "a key")} = Leertaste
            ${messageId("Double", "a modifier key tapped twice")} = Doppelt
            """.trimIndent(),
        ),
    )

    @Test
    fun aChordReadsInTheLanguageInUseAndIsKeptInEnglish() {
        val chord = KeyChord(KeyCodes.SPACE, control = true, shift = true)
        assertEquals("Ctrl+Shift+Space", chord.text(mac = false))
        Languages.current = german
        assertEquals("Strg+Umschalt+Leertaste", chord.text(mac = false))
        assertEquals("Doppelt Umschalt", KeyChord.doubleTap(KeyCodes.SHIFT).text(mac = false))
        // macOS's Control key keeps its own label there: German Mac keyboards say ctrl, not Strg.
        assertEquals("Ctrl+Leertaste", KeyChord(KeyCodes.SPACE, macControl = true).text(mac = true))
        assertEquals("Ctrl+Shift+Space", chord.toString())
        assertEquals(chord, KeyChord.parse(chord.toString()))
    }
}
