package com.isycat.editormodule.host

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.extension.PanelSide
import toolkit.ui.Icons
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Panels over the documents keep where the person leaves them, stack in the order they were moved to, and start over on reset. */
class OverPanelsTest {
    private val icon: ImageVector = Icons.Search
    private val left = OverPanel("left", { "Left" }, icon, OverPlace(PanelSide.LEFT, collapsed = false, width = 272.dp))
    private val right = OverPanel("right", { "Right" }, icon, OverPlace(PanelSide.RIGHT, collapsed = false, width = 320.dp))

    private fun kept(store: MutableMap<String, String>) = OverPanels(listOf(left, right), { store[it] }, { key, value -> store[key] = value })

    @Test
    fun aPlaceIsKeptAsItsEdgeStackStateWidthAndWhereItFloats() {
        val store = mutableMapOf<String, String>()
        val panels = kept(store)
        val floating = OverPlace(PanelSide.RIGHT, collapsed = true, width = 300.dp, at = DpOffset(480.dp, 120.dp))
        panels[left] = floating
        assertEquals("right,collapsed,300,480,120", store["panel.left"])
        assertEquals(floating, kept(store)[left], "read back as it was left")
        panels[left] = OverPlace(PanelSide.LEFT, collapsed = false, width = 272.dp, bottom = true)
        assertEquals("left:bottom,open,272", store["panel.left"])
        assertEquals(right.place, kept(store)[right], "one never moved starts where it starts")
    }

    @Test
    fun anOrderMovedIsKeptAndResetPutsEverythingBack() {
        val store = mutableMapOf<String, String>()
        val panels = kept(store)
        panels.move(right, left)
        assertEquals(listOf(right, left), kept(store).order)
        panels[left] = left.place.copy(collapsed = true)
        panels.reset()
        assertEquals(listOf(left, right), kept(store).order)
        assertEquals(left.place, kept(store)[left])
    }

    @Test
    fun foldingTogglesAndUnfoldingOnlyOpens() {
        val panels = OverPanels(listOf(left, right), null)
        panels.fold(left)
        assertEquals(true, panels[left].collapsed)
        panels.unfold(left)
        panels.unfold(left)
        assertEquals(false, panels[left].collapsed)
        assertNull(OverPlace.read("bottom,open,272"), "over the documents a panel docks left or right")
        assertNull(OverPlace.read("left,open,20"), "no narrower than a panel can be made")
        assertNull(OverPlace.read("right:middle,open,320"), "a stack at the top or the bottom, no other")
        assertNull(OverPlace.read("left,open,272,480"), "half a place is no place")
    }

    @Test
    fun theHostsMenuListsEachPanelTickedWhileOpenAndItsRowFoldsIt() {
        val over = OverPanels(listOf(left, right), null)
        val settings = HostSettings(null, com.isycat.editormodule.Command.STANDARD, EditorProgram.SCOPES, overPanels = over)
        val documents = HostDocuments(
            "Panels", HostExtensions.of(emptyList()), com.isycat.editormodule.Log(), NoDialogs,
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined), settings = settings,
        )
        fun row() = hostMenu(documents, EditorProgram("panels", "Panels") {}) {}.first { it.label == "Left" }
        assertEquals(true, row().checked)
        row().action()
        assertEquals(true, over[left].collapsed, "its row folds it to its title")
        assertEquals(false, row().checked)
    }

    @Test
    fun theStoreIsReadOnceAndAnOrderNamesEachPanelOnce() {
        val store = mutableMapOf("panel.left" to "right,collapsed,300,480,120", "panel.order" to "right,right,left")
        var reads = 0
        val panels = OverPanels(listOf(left, right), { reads++; store[it] }, { key, value -> store[key] = value })
        val made = reads
        repeat(3) { panels[left]; panels[right] }
        assertEquals(made, reads, "what is drawn every frame never reads the store")
        assertEquals(PanelSide.RIGHT, panels[left].side, "read as it was left")
        assertEquals(listOf(right, left), panels.order)
    }
}
