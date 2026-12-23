package toolkit.appshell

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import toolkit.files.Preferences
import toolkit.text.English
import toolkit.text.Languages
import toolkit.text.Pseudo
import toolkit.text.loc
import toolkit.ui.EditorTheme
import toolkit.ui.Label
import toolkit.ui.SearchBar

/** A program that makes its settings as it is first composed shows the language chosen (EDITOR-25). */
@OptIn(ExperimentalTestApi::class)
class SettingsInCompositionTest {
    private val directory = Files.createTempDirectory("settings")

    @AfterTest
    fun english() {
        Languages.current = English
        SearchBar.shown = true
        directory.toFile().deleteRecursively()
    }

    @Test
    fun theLanguageChosenShowsFromTheFirstComposition() {
        InterfaceSettings(Preferences(directory)).run {
            chooseLanguage(Pseudo.code)
            chooseSearchBar(false)
        }
        Languages.current = English
        SearchBar.shown = true
        val composed = ArrayList<String>()
        runComposeUiTest {
            setContent {
                EditorTheme {
                    Column {
                        // Read before the settings are made, too.
                        Label("Open".loc, Modifier.testTag("before"))
                        remember { InterfaceSettings(Preferences(directory)) }
                        Label("Save".loc.also { composed += it }, Modifier.testTag("after"))
                    }
                }
            }
            waitForIdle()
            onNodeWithTag("before").assertTextEquals(Pseudo.pseudo("Open"))
            onNodeWithTag("after").assertTextEquals(Pseudo.pseudo("Save"))
        }
        assertEquals(setOf(Pseudo.pseudo("Save")), composed.toSet(), "never in English first")
        assertEquals(Pseudo, Languages.current)
        assertEquals(false, SearchBar.shown)
    }
}
