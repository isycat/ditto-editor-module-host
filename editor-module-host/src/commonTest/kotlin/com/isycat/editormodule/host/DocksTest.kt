package com.isycat.editormodule.host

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
