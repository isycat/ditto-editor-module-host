package toolkit.appshell

import toolkit.ui.InterfaceLook
import com.isycat.compose.ditto.BarFill
import com.isycat.compose.ditto.TabLook
import androidx.compose.ui.test.performClick
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import toolkit.files.Preferences
import toolkit.ui.EditorTheme

/** Keeping unsaved work against a crash is on by default, persisted across programs sharing preferences, and shown in InterfaceRows. */
@OptIn(ExperimentalTestApi::class)
class InterfaceKeepUnsavedWorkTest {
    @Test
    fun keepUnsavedWorkDefaultsOnPersistsNotifiesAndResets() {
        val store = Preferences(Files.createTempDirectory("interface-recovery"))
        val settings = InterfaceSettings(store)
        val seen = ArrayList<Boolean>()
        val stop = settings.onKeepUnsavedWorkChanged { seen += it }

        assertTrue(settings.keepUnsavedWork)
        assertFalse(settings.changed)

        settings.chooseKeepUnsavedWork(false)
        assertFalse(settings.keepUnsavedWork)
        assertTrue(settings.changed)
        assertEquals(listOf(false), seen)
        assertFalse(InterfaceSettings(store).keepUnsavedWork, "persisted for every program reading the same preferences")

        settings.reset()
        assertTrue(settings.keepUnsavedWork)
        assertFalse(settings.changed)
        assertEquals(listOf(false, true), seen)
        assertTrue(InterfaceSettings(store).keepUnsavedWork)

        stop()
        settings.chooseKeepUnsavedWork(false)
        assertEquals(listOf(false, true), seen, "unregistered listener is no longer notified")
    }

    @Test
    fun interfaceRowsShowsKeepUnsavedWorkPreference() = runComposeUiTest {
        val settings = InterfaceSettings(null)
        setContent {
            EditorTheme {
                Column(Modifier.width(640.dp)) {
                    InterfaceRows(settings)
                }
            }
        }
        onNodeWithText("Keep unsaved work").assertExists()
    }

    @Test
    fun howTabsDialogsAndActionBarsLookIsChosenAndKept() = runComposeUiTest {
        val store = Preferences(Files.createTempDirectory("interface-look"))
        val settings = InterfaceSettings(store)
        assertTrue(settings.asksActionBar)
        setContent { EditorTheme { Column(Modifier.width(700.dp)) { InterfaceRows(settings) } } }
        onNodeWithText("Underlined").performClick()
        onNodeWithText("Clicky").performClick()
        settings.chooseBlurDialogs(false)
        assertTrue(settings.seeThroughPanels, "on to start with")
        onNodeWithContentDescription("See-through panels").performClick()
        waitForIdle()
        try {
            assertEquals(TabLook.Underlined, InterfaceLook.tabs, "every window's tabs")
            assertFalse(InterfaceLook.blurDialogs || InterfaceLook.seeThroughPanels)
            val again = InterfaceSettings(store)
            assertEquals(TabLook.Underlined to BarFill.Clicky, again.tabLook to again.actionBar)
            assertFalse(again.blurDialogs || again.seeThroughPanels || again.asksActionBar)
        } finally {
            settings.reset()
        }
        assertTrue(InterfaceLook.blurDialogs && InterfaceLook.seeThroughPanels && !settings.changed && !settings.asksActionBar)
    }
}
