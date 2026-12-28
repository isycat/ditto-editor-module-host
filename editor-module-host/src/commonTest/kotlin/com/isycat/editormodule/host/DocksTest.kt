package com.isycat.editormodule.host

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.ImageVector
import toolkit.ui.Icons
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A program's own panels docked on the host, none of the editor's: placed by default, moved, floated, saved and restored; drawn in editor-module-frame (DockPanesTest). */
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
    fun aFoldedHalfIsItsHeadingWhileTheOtherShows() {
        val docks = docks()
        docks.moveTo(console, Dock.RIGHT_LOWER)
        docks.fold(console)
        assertTrue(docks.folds(Dock.RIGHT_LOWER) && docks.paneShown(Pane.RIGHT))
        assertTrue(docks().apply { load(docks.save()) }.folds(Dock.RIGHT_LOWER), "kept with the layout")
        docks.show(console)
        assertFalse(docks.folds(Dock.RIGHT_LOWER), "shown, it unfolds")
        docks.fold(console)
        docks.detach(properties)
        assertFalse(docks.folds(Dock.RIGHT_LOWER), "alone in its pane, it has the pane")
        docks.attach(properties)
        docks.fold(properties)
        assertFalse(docks.paneShown(Pane.RIGHT), "the last one folded takes its pane with it")
    }

    @Test
    fun aTabLetGoOnAColumnOfTabsGoesAmongThemByHeight() {
        val docks = docks()
        docks.moveTo(tree, Dock.BOTTOM)
        val geometry = DockGeometry<Sample>().apply {
            workspace = Rect(0f, 0f, 1000f, 600f)
            this.docks[Dock.BOTTOM] = Rect(0f, 400f, 1000f, 600f)
            tabs[console] = Rect(6f, 406f, 34f, 434f)
            tabs[tree] = Rect(6f, 438f, 34f, 466f)
        }
        fun drop(x: Float, y: Float) = docks.dropAt(Offset(x, y), geometry, 72f, 34f, properties).let { it.dock to it.index }
        // A strip over the dock: the band of the empty left pane takes what is let go at its start.
        assertEquals(Dock.LEFT to 0, drop(20f, 436f))
        assertEquals(Dock.BOTTOM to 2, drop(900f, 410f))
        geometry.columns[Dock.BOTTOM] = 40f
        assertEquals(listOf(Dock.BOTTOM to 0, Dock.BOTTOM to 1, Dock.BOTTOM to 2), listOf(drop(20f, 410f), drop(20f, 436f), drop(20f, 590f)))
        assertEquals(Dock.LEFT to 0, drop(50f, 436f), "beside the column the band is as before")
        assertEquals(Dock.BOTTOM_RIGHT to 0, drop(900f, 410f), "with no strip over it, all its far part splits it")
        assertEquals(Dock.BOTTOM to 2, drop(400f, 410f))
    }

    @Test
    fun aFloatingPanelsPlaceIsKept() {
        val docks = docks()
        docks.detach(tree)
        var stands = FloatingPlace(-20, 40, 700, 500)
        docks.placedBy(tree) { stands }
        val again = docks().apply { load(docks.save()) }
        assertEquals(stands, again.places[tree], "where it stood as the layout was saved")
        stands = FloatingPlace(300, 200, 640, 480, maximised = true)
        docks.attach(tree)
        docks.placedBy(tree, null)
        assertEquals(stands, docks.places[tree], "and as the panel left it")
        assertEquals(stands, docks().apply { load(docks.save()) }.places[tree], "docked again, it still knows")
        docks.reset()
        assertTrue(docks.places.isEmpty(), "the default layout has none")
    }

    @Test
    fun aLayoutOfAnotherVersionGivesWayToTheDefault() {
        val docks = docks().apply { load("layout ${Docks.VERSION - 1}\ndock LEFT CONSOLE CONSOLE\n") }
        assertEquals(listOf(tree), docks.tabs.getValue(Dock.LEFT).toList())
        assertEquals(listOf(console), docks.tabs.getValue(Dock.BOTTOM).toList())
    }
}
