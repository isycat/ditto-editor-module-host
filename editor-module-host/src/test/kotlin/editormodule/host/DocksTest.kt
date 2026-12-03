package editormodule.host

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import toolkit.ui.EditorTheme
import toolkit.ui.Icons
import toolkit.ui.Label
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A program's own panels docked on the host, none of the editor's: placed by default, moved, floated, saved, restored and drawn. */
@OptIn(ExperimentalTestApi::class)
class DocksTest {
    private class Sample(override val name: String, override val document: Boolean = false) : DockPanel {
        override val title: String get() = name.lowercase()
        override val icon: ImageVector get() = Icons.File
    }

    private val model = Sample("MODEL", document = true)
    private val tree = Sample("TREE")
    private val properties = Sample("PROPERTIES")
    private val console = Sample("CONSOLE")
    private val all = listOf(model, tree, properties, console)

    private fun docks() = Docks(
        { name -> all.firstOrNull { it.name == name } },
        listOf(Dock.CENTER to listOf(model), Dock.LEFT to listOf(tree), Dock.RIGHT to listOf(properties), Dock.BOTTOM to listOf(console)),
    )

    @Test
    fun panelsStartWhereTheProgramDocksThem() {
        val docks = docks()
        assertEquals(listOf(tree), docks.tabs.getValue(Dock.LEFT).toList())
        assertEquals(properties, docks.shown(Dock.RIGHT))
        assertTrue(docks.paneShown(Pane.BOTTOM))
    }

    @Test
    fun aLayoutMovedAndFloatedReopensAsItWasLeft() {
        val docks = docks()
        docks.moveTo(console, Dock.RIGHT_LOWER)
        docks.moveTo(tree, Dock.BOTTOM)
        docks.detach(tree)
        docks.rightSplit = 0.6f
        val again = docks().apply { load(docks.save()) }
        assertEquals(listOf(console), again.tabs.getValue(Dock.RIGHT_LOWER).toList())
        assertEquals(listOf(tree), again.detached.toList())
        assertEquals(0.6f, again.rightSplit)
        again.attach(tree)
        assertEquals(listOf(tree), again.tabs.getValue(Dock.BOTTOM).toList(), "a floating panel returns where it was, not where it docks by default")
    }

    @Test
    fun aLayoutOfAnotherVersionGivesWayToTheDefault() {
        val docks = docks().apply { load("layout ${Docks.VERSION - 1}\ndock LEFT CONSOLE CONSOLE\n") }
        assertEquals(listOf(tree), docks.tabs.getValue(Dock.LEFT).toList())
        assertEquals(listOf(console), docks.tabs.getValue(Dock.BOTTOM).toList())
    }

    @Test
    fun thePanesDrawEachDocksTabsAndThePanelInFront() = runComposeUiTest {
        val docks = docks()
        docks.moveTo(console, Dock.RIGHT_LOWER)
        docks.moveTo(tree, Dock.RIGHT)
        docks.show(properties)
        setContent {
            EditorTheme {
                Column(Modifier.size(1000.dp, 600.dp)) {
                    DockedPanels(docks, DockGeometry(), centre = { Label("the model") }) { panel -> Label("${panel.title} here") }
                }
            }
        }
        waitForIdle()
        for (tab in listOf("tree", "properties", "console")) onNodeWithText(tab).assertExists()
        onNodeWithText("properties here").assertExists()
        onNodeWithText("tree here").assertDoesNotExist()
        onNodeWithText("console here").assertExists()
        assertTrue(!docks.paneShown(Pane.BOTTOM) && !docks.paneShown(Pane.LEFT), "the emptied panes draw nothing")
    }
}
