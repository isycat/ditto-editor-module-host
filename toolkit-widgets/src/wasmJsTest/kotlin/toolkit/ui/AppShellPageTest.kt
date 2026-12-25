package toolkit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import toolkit.ui.model.UndoStack
import kotlin.test.Test

/** An app's page ([AppShell]) as documents open, close and are turned to: its title bar is composed again each time. */
@OptIn(ExperimentalTestApi::class)
class AppShellPageTest {
    private class Page(override val title: String) : ShellDocument {
        override val dirty = false
        override val undo = UndoStack()

        @Composable
        override fun Content(modifier: Modifier) = Label("The page of $title")

        override fun close() = Unit
    }

    @Test
    fun documentsOpenAndClose() = runComposeUiTest {
        val state = ShellState<Page> { true }
        var more by mutableStateOf("Open")
        setContent {
            val label = more
            EditorTheme { Box(Modifier.size(1100.dp, 700.dp)) { AppShell(state, Icons.File, listOf(MenuItem("New") {}, MenuItem(label) {}), "Ctrl+Z", "Ctrl+Y", "Ctrl+Space", appName = "Pages") { Label("Start") } } }
        }
        waitForIdle()
        onNodeWithText("Start").assertExists()
        val first = Page("first")
        state.show(first)
        waitForIdle()
        onNodeWithText("The page of first").assertExists()
        // The page changes its menu, and so composes the shell again itself.
        more = "Open another"
        waitForIdle()
        state.show(Page("second"))
        waitForIdle()
        state.menuOpen = true
        waitForIdle()
        state.menuOpen = false
        state.front = first
        waitForIdle()
        state.close(first)
        waitForIdle()
        onNodeWithText("The page of second").assertExists()
        state.showStart()
        waitForIdle()
        onNodeWithText("Start").assertExists()
    }
}
