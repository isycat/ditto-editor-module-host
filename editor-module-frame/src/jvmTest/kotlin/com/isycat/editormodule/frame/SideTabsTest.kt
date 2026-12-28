package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.extension.NamedThing
import com.isycat.editormodule.extension.PanelAction
import com.isycat.compose.ditto.DittoSizes
import com.isycat.editormodule.host.Dock
import com.isycat.editormodule.host.DockGeometry
import com.isycat.editormodule.host.DockPanel
import com.isycat.editormodule.host.DockSizes
import com.isycat.editormodule.host.Docks
import com.isycat.editormodule.host.Pane
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import toolkit.ui.AddMenu
import toolkit.ui.EditorTheme
import toolkit.ui.Icons
import toolkit.ui.Label

/** The bottom pane's tabs down its left edge, and a panel alone there dragged by its icon ([DockLook.sideTabs]). */
@OptIn(ExperimentalTestApi::class)
class SideTabsTest {
    private class Sample(override val name: String, override val title: String, override val icon: ImageVector) : DockPanel {
        override val document get() = false
    }

    private val assets = Sample("ASSETS", "Assets", Icons.File)
    private val code = Sample("CODE", "Code", Icons.Settings)
    private val console = Sample("CONSOLE", "Console", Icons.Lock)
    private val layers = Sample("LAYERS", "Layers", Icons.File)
    private val all = listOf(assets, code, console, layers)
    private var cleared = 0

    private val docks = object : Docks<Sample>({ name -> all.firstOrNull { it.name == name } }, listOf(Dock.BOTTOM to listOf(assets, code, console), Dock.RIGHT to listOf(layers))) {
        override fun topRow(panel: Sample): (@Composable RowScope.() -> Unit)? = if (panel == code || panel == layers) null else {
            {
                Label("${panel.title} row")
                if (panel == assets) AddMenu("Add an asset") { emptyList() }
            }
        }

        override fun topRowLine(panel: Sample) = panel != console
        override fun headingActions(panel: Sample) = if (panel == console) listOf(PanelAction("Clear", Icons.Close) { cleared++ }) else emptyList()
        override fun namedThing(panel: Sample) = if (panel == code) NamedThing("Crate.kt") else null
    }
    private val geometry = DockGeometry<Sample>()

    /** How large a button is, as each tab here. */
    private val button = DittoSizes.Compact.control

    @BeforeTest
    fun turnOn() {
        DockLook.sideTabs = true
    }

    @AfterTest
    fun turnOff() {
        DockLook.sideTabs = false
        DockLook.bottomUnderLeft = false
    }

    private fun ComposeUiTest.show() = setContent {
        EditorTheme {
            Column(Modifier.size(1000.dp, 600.dp)) {
                DockedPanels(docks, geometry, centre = {}) { panel ->
                    Column(Modifier.fillMaxSize()) {
                        PanelTopRow(docks, panel)
                        Box(Modifier.fillMaxSize()) { Label("${panel.title} here") }
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.icon(name: String): DpRect = onNodeWithContentDescription(name).getUnclippedBoundsInRoot()

    private val isTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    /** Where the bottom pane begins: its height is [Docks.bottomHeight], at the window's foot. */
    private val top = 600.dp - Docks.DEFAULT_BOTTOM

    @Test
    fun theTabsAreIconsDownTheLeftEdge() = runComposeUiTest {
        show()
        for ((at, name) in listOf("Assets", "Code", "Console").withIndex()) {
            val y = top + 5.dp + (button + 4.dp) * at
            assertEquals(DpRect(4.dp, y, 4.dp + button, y + button), icon(name))
        }
        onNodeWithText("Console").assertDoesNotExist()
        onNodeWithContentDescription("Assets").assertIsSelected()
        // The panel's own row is all there is above what it shows, right of the column and its line.
        val row = onNodeWithText("Assets row").getUnclippedBoundsInRoot()
        assertEquals(4.dp + button + 4.dp + 1.dp + 6.dp, row.left)
        assertEquals((top + 17.dp).value, (row.top + row.bottom).value / 2, 1f)
        // The row's line is between the two.
        assertEquals(top + 35.dp, onNodeWithText("Assets here").getUnclippedBoundsInRoot().top)
        // The other panes keep their names on top.
        onNodeWithText("Layers").assertExists()
    }

    @Test
    fun whatAddsInAPanelsOwnRowIsAsLargeAsItsOtherButtons() = runComposeUiTest {
        show()
        assertEquals(button to button, icon("Add an asset").let { it.right - it.left to it.bottom - it.top })
    }

    @Test
    fun aPressBringsAPanelForwardAndARightPressOffersItsMenu() = runComposeUiTest {
        show()
        onNodeWithContentDescription("Clear").assertDoesNotExist()
        onNodeWithContentDescription("Console").assertIsNotSelected().performClick()
        assertEquals(console, docks.shown(Dock.BOTTOM))
        // It has no line between its row and what it shows.
        assertEquals(top + 34.dp, onNodeWithText("Console here").getUnclippedBoundsInRoot().top)
        onNodeWithContentDescription("Clear").performClick()
        assertEquals(1, cleared)
        onNodeWithContentDescription("Code").performMouseInput { rightClick() }
        for (entry in listOf("Fold", "Dock left", "Float")) onNodeWithText(entry).assertExists()
    }

    @Test
    fun aDoubleClickOnAnEdgePutsItBack() = runComposeUiTest {
        docks.defaultSizes = DockSizes(bottomSplit = 0.6f)
        docks.moveTo(console, Dock.BOTTOM_RIGHT)
        docks.bottomSplit = 0.3f
        docks.bottomHeight = 300.dp
        show()
        val part = geometry.docks.getValue(Dock.BOTTOM_RIGHT)
        onRoot().performMouseInput { doubleClick(Offset(part.left - 1, part.center.y)) }
        waitForIdle()
        assertEquals(0.6f to 300.dp, docks.bottomSplit to docks.bottomHeight)
        onRoot().performMouseInput { doubleClick(Offset(part.left / 2, part.top - 1)) }
        waitForIdle()
        assertEquals(Docks.DEFAULT_BOTTOM, docks.bottomHeight)
    }

    @Test
    fun aPanelWithoutARowIsHeadedByWhatItSays() = runComposeUiTest {
        show()
        onNodeWithContentDescription("Code").performClick()
        onNodeWithText("Crate.kt").assertExists()
        assertEquals(top + 34.dp, onNodeWithText("Code here").getUnclippedBoundsInRoot().top)
    }

    @Test
    fun aPanelAloneInItsPartIsDraggedByItsIcon() = runComposeUiTest {
        docks.moveTo(console, Dock.BOTTOM_RIGHT)
        show()
        val grip = onNodeWithContentDescription("Console")
        grip.assert(!isTab)
        val at = grip.getUnclippedBoundsInRoot()
        val part = with(density) { geometry.docks.getValue(Dock.BOTTOM_RIGHT).left.toDp() }
        assertEquals(DpRect(part + 6.dp, top + (34.dp - button) / 2, part + 6.dp + button, top + (34.dp + button) / 2), at, "first in its top row")
        assertEquals(at.right + 6.dp, onNodeWithText("Console row").getUnclippedBoundsInRoot().left)
        onNodeWithContentDescription("Assets").assert(isTab)
        grip.performMouseInput { rightClick() }
        onNodeWithText("Dock left").assertExists()
        onNodeWithText("Fold").performClick()
        // Folded, it is its icon in the column's width, and a press shows it again.
        assertTrue(docks.folds(Dock.BOTTOM_RIGHT))
        waitForIdle()
        onNodeWithContentDescription("Console").assertIsNotSelected()
        assertEquals(button.value + 8, geometry.docks.getValue(Dock.BOTTOM_RIGHT).width / density.density, 0.6f)
        onNodeWithContentDescription("Console").performClick()
        assertTrue(!docks.folds(Dock.BOTTOM_RIGHT))
        // Let go between the other part's icons, it goes there, though the empty left pane has a band along that edge.
        val between = icon("Code").let { Offset(20f, with(density) { it.top.toPx() } + 4) }
        onNodeWithContentDescription("Console").performMouseInput {
            moveTo(center)
            press()
            moveBy(Offset(-30f, 0f))
            moveTo(between - geometry.tabs.getValue(console).topLeft)
            release()
        }
        waitForIdle()
        assertEquals(listOf(assets, console, code), docks.tabs.getValue(Dock.BOTTOM).toList())
        assertTrue(docks.shownTabs(Dock.BOTTOM_RIGHT).isEmpty() && docks.paneShown(Pane.BOTTOM))
    }

    @Test
    fun aTabLetGoOnTheRightPartSplitsThePane() = runComposeUiTest {
        show()
        val from = geometry.tabs.getValue(code)
        val pane = geometry.docks.getValue(Dock.BOTTOM)
        onNodeWithContentDescription("Code").performMouseInput {
            moveTo(center)
            press()
            moveBy(Offset(30f, 0f))
            // As high as the panel's row, where a strip over it would have taken it.
            moveTo(Offset(pane.right - 40f, pane.top + 10f) - from.topLeft)
            release()
        }
        waitForIdle()
        assertEquals(listOf(code), docks.tabs.getValue(Dock.BOTTOM_RIGHT).toList())
        onNodeWithContentDescription("Code").assert(!isTab)
        onNodeWithText("Crate.kt").assertExists()
    }

    @Test
    fun theBottomPaneRunsUnderTheLeftOneWhereAskedAndNotUnderTheRight() = runComposeUiTest {
        docks.moveTo(code, Dock.LEFT)
        show()
        fun rect(dock: Dock) = geometry.docks.getValue(dock)
        val left = rect(Dock.LEFT)
        assertEquals(600f, left.bottom / density.density, 0.6f)
        assertTrue(rect(Dock.BOTTOM).left > left.right)
        DockLook.bottomUnderLeft = true
        waitForIdle()
        assertEquals(0f, rect(Dock.BOTTOM).left)
        assertTrue(rect(Dock.BOTTOM).right < rect(Dock.RIGHT).left)
        assertEquals(600f, rect(Dock.RIGHT).bottom / density.density, 0.6f)
        assertTrue(rect(Dock.LEFT).bottom < rect(Dock.BOTTOM).top && rect(Dock.LEFT).width == left.width)
        assertTrue(rect(Dock.CENTER).left > rect(Dock.LEFT).right)
    }

    @Test
    fun turnedOffTheRowStandsUnderTheNames() = runComposeUiTest {
        DockLook.sideTabs = false
        show()
        onNodeWithText("Console").assertExists()
        val row = onNodeWithText("Assets row").getUnclippedBoundsInRoot()
        assertEquals((top + 51.dp).value, (row.top + row.bottom).value / 2, 1f)
        assertTrue(geometry.columns.isEmpty())
    }
}
