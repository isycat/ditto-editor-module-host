package com.isycat.editormodule.frame

import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.extension.HeldThing
import com.isycat.editormodule.extension.HeldThings
import com.isycat.editormodule.extension.NamedThing
import com.isycat.editormodule.extension.PanelAction
import com.isycat.editormodule.host.Dock
import com.isycat.editormodule.host.DockGeometry
import com.isycat.editormodule.host.DockPanel
import com.isycat.editormodule.host.Docks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import toolkit.text.Languages
import toolkit.text.Pseudo
import toolkit.text.loc
import toolkit.ui.EditorTheme
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.MenuItem

/** The headings over docked panels: the thing one shows, what it offers and the things it holds. */
@OptIn(ExperimentalTestApi::class)
class PanelHeadingsTest {
    private class Sample(override val name: String, override val title: String) : DockPanel {
        override val document get() = false
        override val icon: ImageVector get() = Icons.File
    }

    private val tree = Sample("TREE", "Hierarchy")
    private val layers = Sample("LAYERS", "Layers")
    private val inspector = Sample("INSPECTOR", "Inspector")
    private val all = listOf(tree, layers, inspector)

    private var shown by mutableStateOf("Ball")
    private var icon by mutableStateOf<ImageVector?>(Icons.Settings)
    private var worded by mutableStateOf(emptyList<PanelAction>())
    private var kind by mutableStateOf("")
    private var locked by mutableStateOf(false)
    private var chosen by mutableStateOf<Any?>(null)
    private val things = mutableStateListOf("Crate", "Sun")
    private var made = ""

    private val docks = object : Docks<Sample>(
        { name -> all.firstOrNull { it.name == name } },
        listOf(Dock.RIGHT to listOf(tree, layers), Dock.RIGHT_LOWER to listOf(inspector)),
    ) {
        override fun namedThing(panel: Sample) = if (panel == inspector) NamedThing(shown, icon, "Holds a mesh", kind) else null
        override fun headingEntries(panel: Sample) = if (panel == inspector) listOf(MenuItem("Copy stable id")) else emptyList()
        override fun headingActions(panel: Sample) = when (panel) {
            tree -> listOf(PanelAction("Create", Icons.Plus, menu = { listOf(MenuItem("Cube") { made = "cube" }, MenuItem("Light", children = listOf(MenuItem("Lamp") { made = "lamp" }))) }))
            inspector -> listOf(PanelAction("Lock", Icons.Lock, on = locked) { locked = !locked }) + worded
            else -> emptyList()
        }
        override fun heldThings(panel: Sample) = if (panel != inspector) null else HeldThings(
            things.map { HeldThing(it, NamedThing(it, Icons.File, kind = if (it == "Sun") "Light" else "")) { listOf(MenuItem("Rename $it")) } },
            chosen, { chosen = it }, { key -> things.remove(key); if (chosen == key) chosen = null },
        )
    }

    private fun ComposeUiTest.show(loneTabs: Boolean = true) = setContent {
        EditorTheme {
            Column(Modifier.size(1000.dp, 600.dp)) {
                DockedPanels(docks, DockGeometry(), centre = {}, loneTabs = loneTabs) { panel -> Label("${panel.name} here", Modifier.fillMaxSize()) }
            }
        }
    }

    @Test
    fun aPanelIsHeadedByTheThingItShows() = runComposeUiTest {
        show(loneTabs = false)
        onNodeWithText("Ball").assertIsSelected().assertHeightIsEqualTo(34.dp)
        onNodeWithText("Inspector").assertDoesNotExist()
        shown = "Lamp"
        waitForIdle()
        onNodeWithText("Lamp").assertExists()
        onNodeWithText("Ball").assertDoesNotExist()
        // The thing's own entries and, after them, what every panel's heading can do.
        onNodeWithText("Lamp").performMouseInput { rightClick() }
        for (entry in listOf("Copy stable id", "Fold", "Dock left", "Float")) onNodeWithText(entry).assertExists()
    }

    @Test
    fun aButtonTurnedOffSaysWhyAndOneHasAColourOfItsOwn() = runComposeUiTest {
        worded = listOf(PanelAction("Play", Icons.Play, enabled = false, why = "Nothing to play"), PanelAction("Record", Icons.Play, color = Color.Red))
        show()
        onNodeWithContentDescription("Play").performMouseInput { moveTo(center) }
        mainClock.advanceTimeBy(2000)
        onNodeWithText("Nothing to play", substring = true).assertExists()
        val red = onNodeWithContentDescription("Record").captureToImage().toPixelMap()
        assertTrue((0 until red.width).any { x -> (0 until red.height).any { y -> red[x, y].let { it.red > 0.8f && it.green < 0.3f } } }, "its icon is not drawn in its colour")
    }

    @Test
    fun aLonePanelWithoutATabIsHeadedByItsThingItsTitleOrNothing() = runComposeUiTest {
        var titled by mutableStateOf(false)
        var named by mutableStateOf(true)
        val lone = object : Docks<Sample>({ name -> all.firstOrNull { it.name == name } }, listOf(Dock.RIGHT to listOf(inspector), Dock.LEFT to listOf(tree))) {
            override fun loneTab(panel: Sample) = panel != inspector
            override fun loneTitle(panel: Sample) = titled
            override fun namedThing(panel: Sample) = if (panel == inspector && named) NamedThing("Lerp", Icons.Settings, kind = "Maths") else null
            override fun headingActions(panel: Sample) = if (panel == inspector && named) listOf(PanelAction("Lock", Icons.Lock) { locked = true }) else emptyList()
        }
        setContent {
            EditorTheme {
                Column(Modifier.size(1000.dp, 600.dp)) {
                    DockedPanels(lone, DockGeometry(), centre = {}, loneTabs = true) { panel -> Label("${panel.name} here", Modifier.fillMaxSize().testTag(panel.name)) }
                }
            }
        }
        fun top() = onNodeWithTag("INSPECTOR").getUnclippedBoundsInRoot()
        val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        onNodeWithText("Hierarchy").assert(tab)
        onNode(hasText("Lerp") and tab).assertDoesNotExist()
        assertEquals(36.dp, top().top)
        val name = onNodeWithText("Lerp").getUnclippedBoundsInRoot()
        assertEquals(top().left + 36.dp, name.left)
        assertEquals(name.right + 8.dp, onNodeWithText("Maths").getUnclippedBoundsInRoot().left)
        onNodeWithContentDescription("Lock").performClick()
        assertTrue(locked)
        // Its menu is a tab's.
        onNodeWithText("Lerp").performMouseInput { rightClick() }
        onNodeWithText("Dock left").assertExists()
        onNodeWithText("Fold").performClick()
        waitForIdle()
        lone.show(inspector)
        waitForIdle()

        named = false
        waitForIdle()
        onNodeWithText("Inspector").assertDoesNotExist()
        assertEquals(0.dp, top().top)

        titled = true
        waitForIdle()
        assertEquals(34.dp, top().top)
        assertEquals(top().left + 12.dp, onNodeWithText("Inspector").getUnclippedBoundsInRoot().left)
        onNode(hasText("Inspector") and tab).assertDoesNotExist()

        // Beside another it has its tab.
        lone.moveTo(tree, Dock.RIGHT)
        waitForIdle()
        onNodeWithText("Inspector").assert(tab)
    }

    @Test
    fun aThingsNameIsNotTranslatedAndATitleIs() = runComposeUiTest {
        val before = Languages.current
        try {
            Languages.current = Pseudo
            shown = "Layers"
            show()
            // One tab alone reads so: the panel called Layers is named in the language shown.
            onNodeWithText("Layers").assertIsSelected()
            onNodeWithText("Layers".loc).assertIsNotSelected()
        } finally {
            Languages.current = before
        }
    }

    @Test
    fun choosingATabMovesNothing() = runComposeUiTest {
        show()
        val before = onNodeWithText("Layers").getUnclippedBoundsInRoot()
        onNodeWithText("Layers").assertIsNotSelected().performClick()
        onNodeWithText("Layers").assertIsSelected()
        assertTrue(before.right - before.left > 40.dp, "its name has room")
        assertEquals(before, onNodeWithText("Layers").getUnclippedBoundsInRoot())
    }

    @Test
    fun thePanelInFrontOffersItsActions() = runComposeUiTest {
        show()
        onNodeWithContentDescription("Lock").performClick()
        assertTrue(locked)
        onNodeWithContentDescription("Create").performClick()
        onNodeWithText("Cube").performClick()
        assertEquals("cube", made)
        onNodeWithText("Layers").performClick()
        onNodeWithContentDescription("Create").assertDoesNotExist()
    }

    @Test
    fun anActionWithoutAnIconIsSaidInWords() = runComposeUiTest {
        worded = listOf(PanelAction("Open the entity") { made = "opened" }, PanelAction("More", menu = { listOf(MenuItem("Cone") { made = "cone" }) }))
        show()
        onNodeWithText("Open the entity").performClick()
        assertEquals("opened", made)
        onNodeWithText("More").performClick()
        onNodeWithText("Cone").performClick()
        assertEquals("cone", made)
        // The strip is as high as without it.
        onNodeWithText("Ball").assertHeightIsEqualTo(34.dp)
        worded = listOf(PanelAction("Open the entity", enabled = false) { made = "again" })
        waitForIdle()
        onNodeWithText("Open the entity").performClick()
        assertEquals("cone", made)
    }

    @Test
    fun theProgramOpensAnActionsMenuByName() = runComposeUiTest {
        docks.show(layers)
        show()
        assertTrue(!docks.openMenu(inspector, "Lock") && !docks.openMenu(tree, "Delete"), "neither is a menu")
        assertEquals(null, docks.menuOpen)
        // Behind another panel, it comes to the front, and the submenu asked for shows.
        assertTrue(docks.openMenu(tree, "Create", listOf("Light")))
        waitForIdle()
        onNodeWithText("Hierarchy").assertIsSelected()
        onNodeWithText("Cube").assertExists()
        onNodeWithText("Lamp").performClick()
        waitForIdle()
        assertEquals("lamp", made)
        assertEquals(null, docks.menuOpen, "closed by the choice")
        docks.openMenu(tree, "Create")
        waitForIdle()
        onNodeWithText("Lamp").assertDoesNotExist()
        docks.menuOpen = null
        waitForIdle()
        onNodeWithText("Cube").assertDoesNotExist()
        // Its panel put behind another, its menu goes and stays away.
        docks.openMenu(tree, "Create")
        waitForIdle()
        docks.show(layers)
        waitForIdle()
        assertEquals(null, docks.menuOpen)
    }

    @Test
    fun aThingWithoutAnIconIsHeadedByItsNameAlone() = runComposeUiTest {
        show()
        val before = onNodeWithText("Ball").getUnclippedBoundsInRoot()
        icon = null
        waitForIdle()
        val after = onNodeWithText("Ball").assertIsSelected().getUnclippedBoundsInRoot()
        assertEquals(before.left, after.left)
        // The icon's 16 and the 6 after it are gone, not left empty.
        assertEquals(22f, ((before.right - before.left) - (after.right - after.left)).value, 0.6f)
    }

    @Test
    fun theKindOfThingShownStandsAtTheEnd() = runComposeUiTest {
        kind = "Maths"
        show()
        val word = onNodeWithText("Maths").getUnclippedBoundsInRoot()
        val lock = onNodeWithContentDescription("Lock").getUnclippedBoundsInRoot()
        // 8 after it, and the 2 between all that stands in the strip.
        assertEquals(10f, (lock.left - word.right).value, 0.6f)
        assertEquals((lock.top + lock.bottom).value / 2, (word.top + word.bottom).value / 2, 1f)
        // A thing held has its own, or none.
        onNodeWithText("Sun").performClick()
        onNodeWithText("Light").assertExists()
        onNodeWithText("Maths").assertDoesNotExist()
        onNodeWithText("Crate").performClick()
        onNodeWithText("Light").assertDoesNotExist()
        onNodeWithText("Maths").assertDoesNotExist()
        onNodeWithText("Ball").performClick()
        kind = "A kind with a name far longer than the heading has room for"
        waitForIdle()
        val long = onNodeWithText(kind).getUnclippedBoundsInRoot()
        assertTrue(long.right - long.left <= 120.dp, "it leaves the tabs their room")
        kind = ""
        waitForIdle()
        onNodeWithText("Ball").assertIsSelected()
        assertEquals(lock, onNodeWithContentDescription("Lock").getUnclippedBoundsInRoot())
    }

    @Test
    fun aThingHeldIsChosenAndClosed() = runComposeUiTest {
        show()
        onNodeWithText("Crate").performClick()
        assertEquals<Any?>("Crate", chosen)
        onNodeWithText("Crate").assertIsSelected()
        onNodeWithText("Ball").assertIsNotSelected().performClick()
        assertEquals(null, chosen)
        onNodeWithText("Crate").performMouseInput { click(button = MouseButton.Tertiary) }
        assertEquals(listOf("Sun"), things.toList())
        onNodeWithText("Sun").performMouseInput { rightClick() }
        onNodeWithText("Rename Sun").assertExists()
        onNodeWithText("Close").performClick()
        assertEquals(emptyList(), things.toList())
        things += "Fence"
        waitForIdle()
        onNode(hasContentDescription("Close Fence") and hasClickAction()).performClick()
        assertEquals(emptyList(), things.toList())
        assertEquals(null, chosen, "its cross doesn't choose it first")
    }

    @Test
    fun aLongNameIsCutAndItsCrossStays() = runComposeUiTest {
        things[0] = "A crate with a name far longer than any tab has room for"
        show()
        val tab = onNodeWithText(things[0]).getUnclippedBoundsInRoot()
        assertEquals(170.dp, tab.right - tab.left)
        onNodeWithContentDescription("Close ${things[0]}").performClick()
        assertEquals(listOf("Sun"), things.toList())
    }

    @Test
    fun aPanelInAWindowOfItsOwnKeepsItsHeading() = runComposeUiTest {
        docks.detach(inspector)
        setContent { EditorTheme { DetachedPanelBody(inspector, docks) {} } }
        onNodeWithText("Ball").assertIsSelected()
        onNodeWithText("Crate").performClick()
        assertEquals<Any?>("Crate", chosen)
        onNodeWithContentDescription("Lock").performClick()
        assertTrue(locked)
        onNodeWithContentDescription("Dock this panel back into the main window").performClick()
        assertEquals(Dock.RIGHT_LOWER, docks.dockOf(inspector))
    }
}
