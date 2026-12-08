package com.isycat.editormodule.frame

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
}
