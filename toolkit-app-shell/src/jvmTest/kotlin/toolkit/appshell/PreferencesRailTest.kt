package toolkit.appshell

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import toolkit.ui.EditorTheme
import toolkit.ui.Icons
import toolkit.ui.Label
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Preferences lists its pages down a rail at the left, as an IDE's settings list their sections, never as a row of
 * tabs across the top: each page whole, one under another, the page shown beside them; a click shows another.
 */
@OptIn(ExperimentalTestApi::class)
class PreferencesRailTest {
    private fun page(title: String) = PreferencesPage(title, Icons.Search, "What $title holds") { Label("$title page") }

    @Test
    fun thePagesStandDownARailAtTheLeftOfWhatIsShown() = runComposeUiTest {
        val pages = listOf(page("General"), page("Quick actions"), page("Keyboard"))
        var shown by mutableStateOf(pages.first())
        setContent { EditorTheme { PreferencesContent(pages, shown, Modifier.size(820.dp, 600.dp)) { shown = it } } }
        waitForIdle()
        val places = pages.map { onNodeWithText(it.title).getBoundsInRoot() }
        val content = onNodeWithText("General page").getBoundsInRoot()
        assertEquals(1, places.map { it.left }.distinct().size, "every page starts at the same left: $places")
        assertTrue(places.zipWithNext().all { (above, below) -> below.top >= above.bottom }, "one under another: $places")
        assertTrue(places.all { it.right <= content.left }, "the rail is left of the page shown: $places, $content")
        onNodeWithText("Keyboard").performClick()
        waitForIdle()
        onNodeWithText("Keyboard page").assertExists()
    }

    @Test
    fun aPageUnderAnotherStandsUnderItAStepInAndIsFoundByName() = runComposeUiTest {
        val kotlin = page("Kotlin")
        val code = PreferencesPage("Code", Icons.Search, "What Code holds", pages = listOf(kotlin)) { Label("Code page") }
        val pages = listOf(page("General"), code, page("Keyboard"))
        assertSame(kotlin, preferencesPageNamed(pages, "kotlin"))
        var shown by mutableStateOf(pages.first())
        setContent { EditorTheme { PreferencesContent(pages, shown, Modifier.size(820.dp, 600.dp)) { shown = it } } }
        waitForIdle()
        // Only while Code or a page under it is open.
        onNodeWithText("Kotlin").assertDoesNotExist()
        onNodeWithText("Code").performClick()
        waitForIdle()
        val codePlace = onNodeWithText("Code", useUnmergedTree = true).getBoundsInRoot()
        val kotlinPlace = onNodeWithText("Kotlin", useUnmergedTree = true).getBoundsInRoot()
        val keyboardPlace = onNodeWithText("Keyboard", useUnmergedTree = true).getBoundsInRoot()
        assertTrue(kotlinPlace.top >= codePlace.bottom && keyboardPlace.top >= kotlinPlace.bottom, "under Code, above Keyboard: $codePlace $kotlinPlace $keyboardPlace")
        assertTrue(kotlinPlace.left > codePlace.left, "a step in: $codePlace $kotlinPlace")
        onNodeWithText("Kotlin").performClick()
        waitForIdle()
        onNodeWithText("Kotlin page").assertExists()
    }

    @Test
    fun aRailLongerThanTheWindowScrollsToItsLastPage() = runComposeUiTest {
        val languages = (1..30).map { page("Language $it") }
        val code = PreferencesPage("Code", Icons.Search, "What Code holds", pages = languages) { Label("Code page") }
        val pages = listOf(page("General"), code)
        var shown by mutableStateOf(pages.first())
        setContent { EditorTheme { PreferencesContent(pages, shown, Modifier.size(820.dp, 400.dp)) { shown = it } } }
        waitForIdle()
        onNodeWithText("Code").performClick()
        waitForIdle()
        onNodeWithText("Language 30").performScrollTo().performClick()
        waitForIdle()
        onNodeWithText("Language 30 page").assertExists()
        val last = onNodeWithText("Language 30", useUnmergedTree = true).getBoundsInRoot()
        assertTrue(last.bottom.value <= 400f, "scrolled into the window: $last")
    }
}
