package com.isycat.editormodule.frame

import kotlin.test.assertEquals
import toolkit.ui.PanelHeader
import toolkit.ui.MenuItem
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.host.Dock
import com.isycat.editormodule.host.DockGeometry
import com.isycat.editormodule.host.DockPanel
import com.isycat.editormodule.host.Docks
import com.isycat.editormodule.host.Pane
import kotlin.test.Test
import kotlin.test.assertTrue
import toolkit.ui.EditorTheme
import toolkit.ui.Icons
import toolkit.ui.Label

/** A program's own panels docked on the host, as the standard look draws them. */
@OptIn(ExperimentalTestApi::class)
class DockPanesTest {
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

    @Test
    fun aLonePanelCanGoWithoutItsTabWhileTheOthersKeepTheirs() = runComposeUiTest {
        val docks = object : Docks<Sample>({ name -> all.firstOrNull { it.name == name } }, listOf(Dock.LEFT to listOf(tree), Dock.RIGHT to listOf(properties))) {
            override fun loneTab(panel: Sample) = panel != properties
        }
        setContent {
            EditorTheme {
                Column(Modifier.size(1000.dp, 600.dp)) {
                    DockedPanels(docks, DockGeometry(), centre = {}, loneTabs = true) { panel -> Label("${panel.title} here") }
                }
            }
        }
        onNodeWithText("tree").assertExists()
        onNodeWithText("properties here").assertExists()
        onNodeWithText("properties").assertDoesNotExist()
        // Beside another it has its tab, as each does.
        docks.moveTo(tree, Dock.RIGHT)
        waitForIdle()
        for (tab in listOf("tree", "properties")) onNodeWithText(tab).assertExists()
    }

    @Test
    fun aRightPressOnAPanelsHeadingFoldsDocksAndFloats() = runComposeUiTest {
        val docks = object : Docks<Sample>({ name -> all.firstOrNull { it.name == name } }, listOf(Dock.LEFT to listOf(tree), Dock.RIGHT to listOf(properties))) {
            override fun headingEntries(panel: Sample) = if (panel == tree) listOf(MenuItem("New branch")) else emptyList()
        }
        setContent {
            EditorTheme {
                Column(Modifier.size(1000.dp, 600.dp)) {
                    // One panel's tab, and another alone in its dock with a heading of its own.
                    DockedPanels(docks, DockGeometry(), centre = {}, loneTabs = false) { panel -> PanelHeader(panel.title, panel.icon) }
                }
            }
        }
        onNodeWithText("tree").performMouseInput { rightClick() }
        for (entry in listOf("New branch", "Fold", "Dock right", "Float", "Move to")) onNodeWithText(entry).assertExists()
        onNodeWithText("Dock left").assertDoesNotExist()
        onNodeWithText("Dock right").performClick()
        waitForIdle()
        assertEquals(listOf(properties, tree), docks.tabs.getValue(Dock.RIGHT).toList())
        onNodeWithText("properties").performMouseInput { rightClick() }
        onNodeWithText("New branch").assertDoesNotExist()
        onNodeWithText("Fold").performClick()
        waitForIdle()
        assertTrue(!docks.paneShown(Pane.RIGHT))
    }
}
