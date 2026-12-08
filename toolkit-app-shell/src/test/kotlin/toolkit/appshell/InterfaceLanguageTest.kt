package toolkit.appshell

import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import toolkit.files.Preferences
import toolkit.text.English
import toolkit.text.Languages
import toolkit.text.Pseudo
import toolkit.text.loc

class InterfaceLanguageTest {
    @AfterTest
    fun english() {
        Languages.current = English
    }

    @Test
    fun theLanguageChosenShowsAtOnceAndIsKept() {
        val store = Preferences(Files.createTempDirectory("interface"))
        val settings = InterfaceSettings(store)
        assertNull(settings.language)
        settings.chooseLanguage(Pseudo.code)
        assertEquals(Pseudo, Languages.current)
        assertTrue("Save".loc.startsWith("[") && "Save".loc != "Save", "Save".loc)
        assertTrue(settings.changed)
        // Another program reading the same preferences shows it too.
        assertEquals(Pseudo.code, InterfaceSettings(store).language)
        assertEquals(Pseudo, Languages.current)
        settings.reset()
        assertNull(settings.language)
        assertEquals(InterfaceSettings.systemLanguage, Languages.current)
        assertNull(InterfaceSettings(store).language)
    }
}
