package com.isycat.editormodule.frame

import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.PanelPlaces
import com.isycat.editormodule.extension.PanelSide
import com.isycat.editormodule.host.OverPanel
import com.isycat.editormodule.host.OverPanels
import com.isycat.editormodule.host.OverPlace
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A person's own layout goes along where a program goes over from [OverPanels] to the shared panels. */
class OverPanelsHandedOnTest {
    private fun panel(id: String, place: OverPlace) = OverPanel(id, { id }, DittoIcons.Tune, place)

    private val git = panel("git", OverPlace(PanelSide.LEFT, collapsed = false, width = 272.dp, bottom = true))
    private val elements = panel("elements", OverPlace(PanelSide.LEFT, collapsed = false, width = 272.dp))
    private val inspector = panel("inspector", OverPlace(PanelSide.RIGHT, collapsed = false, width = 320.dp))

    private fun kept(store: MutableMap<String, String>) = OverPanels(listOf(git, elements, inspector), { store[it] }, { key, value -> store[key] = value })

    @Test
    fun whatWasNeverChangedHandsOnNothing() {
        val store = mutableMapOf<String, String>()
        assertNull(kept(store).forPanelPlaces())
        kept(store).run {
            fold(elements)
            reset()
        }
        assertEquals(null, kept(store).takeIf { store.values.all(String::isEmpty) }?.forPanelPlaces())
    }

    @Test
    fun sidesFoldsWidthsAndFloatingPlacesAreTakenUp() {
        val store = mutableMapOf<String, String>()
        kept(store).run {
            this[elements] = this[elements].copy(width = 300.dp, collapsed = true)
            this[inspector] = this[inspector].copy(at = DpOffset(480.dp, 120.dp))
        }
        val saved = checkNotNull(kept(store).forPanelPlaces())
        val places = PanelPlaces(listOf("elements"), listOf("inspector", "git"), saved)
        assertEquals(
            setOf("width|Left|300.0", "Left|||true||elements|elements", "Left|||false||git|git", "low|git", "Right|480.0|120.0|false||inspector|inspector"),
            places.saved.lines().toSet(),
        )
        assertEquals(true, places.saved.indexOf("elements|elements") < places.saved.indexOf("git|git"), "the bottom stack stands last")
        assertEquals(true, "low|git" in saved.lines(), "and it is told to the shared panels, which have one there too")
    }
}
