package toolkit.appshell

import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import toolkit.files.Preferences
import toolkit.ui.SearchBar

/** The search bar shows unless the person turns it off, for every program sharing the preferences. */
class InterfaceSearchBarTest {
    @AfterTest
    fun shown() {
        SearchBar.shown = true
    }

    @Test
    fun theSearchBarShowsByDefaultAndHidesWhereTurnedOff() {
        val store = Preferences(Files.createTempDirectory("interface"))
        val settings = InterfaceSettings(store)
        assertTrue(settings.searchBar)
        assertTrue(SearchBar.shown)
        assertFalse(settings.changed)
        settings.chooseSearchBar(false)
        assertFalse(SearchBar.shown, "every window of the process at once")
        assertTrue(settings.changed)
        // Another program reading the same preferences hides it too.
        SearchBar.shown = true
        assertFalse(InterfaceSettings(store).searchBar)
        assertFalse(SearchBar.shown)
        settings.reset()
        assertTrue(settings.searchBar)
        assertTrue(SearchBar.shown)
        assertTrue(InterfaceSettings(store).searchBar)
    }
}
