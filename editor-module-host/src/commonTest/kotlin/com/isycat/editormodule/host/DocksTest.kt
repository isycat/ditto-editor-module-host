package com.isycat.editormodule.host

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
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
    fun aPaneStartsClosedUntilThePersonOpensIt() {
        fun closed(text: String? = null) = docks().apply {
            text?.let(::load)
            closedPanes = setOf(Pane.BOTTOM)
        }
        val docks = closed()
        assertFalse(docks.paneShown(Pane.BOTTOM))
        assertTrue(docks().apply { load(docks.save()) }.paneShown(Pane.BOTTOM), "nothing the person chose")
        docks.show(console)
        assertTrue(docks.paneShown(Pane.BOTTOM))
        assertTrue(closed(docks.save()).paneShown(Pane.BOTTOM), "opened, it stays so in the next run")
        assertTrue(closed().apply { load(docks.save()) }.paneShown(Pane.BOTTOM), "and where the layout is read later")
        docks.showPane(Pane.BOTTOM, false)
        assertFalse(closed(docks.save()).paneShown(Pane.BOTTOM), "closed again")
        docks.showPane(Pane.LEFT, false)
        docks.closedPanes = emptySet()
        assertTrue(docks.paneShown(Pane.BOTTOM))
        assertFalse(docks.paneShown(Pane.LEFT), "the person's own stays")
        docks.closedPanes = setOf(Pane.BOTTOM)
        docks.show(console)
        docks.reset()
        assertFalse(docks.paneShown(Pane.BOTTOM), "back as it starts")
        assertTrue(docks.paneShown(Pane.LEFT))
    }

    @Test
    fun aPanelMovedToAClosedPaneOpensIt() {
        val docks = docks()
        docks.showPane(Pane.BOTTOM, false)
        docks.moveTo(tree, Dock.BOTTOM)
        assertEquals(tree, docks.shown(Dock.BOTTOM))
        assertTrue(docks.paneShown(Pane.BOTTOM))
        docks.detach(tree)
        docks.showPane(Pane.BOTTOM, false)
        docks.attach(tree)
        assertTrue(docks.paneShown(Pane.BOTTOM), "docked back, it shows")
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
    fun aProgramsSizesHoldUntilThePersonHasOnes() {
        val sizes = DockSizes(left = 264.dp, right = 313.dp)
        val docks = docks()
        docks.leftWidth = 500.dp
        docks.defaultSizes = sizes
        assertEquals(500.dp to 313.dp, docks.leftWidth to docks.rightWidth, "dragged before, it stays")
        docks.reset()
        assertEquals(264.dp to 313.dp, docks.leftWidth to docks.rightWidth)
        assertEquals(Docks.DEFAULT_BOTTOM, docks.bottomHeight)
    }

    @Test
    fun aSavedLayoutHasOnlyTheSizesThePersonDragged() {
        val sizes = DockSizes(left = 264.dp, right = 313.dp, bottom = 200.dp)
        fun reopened(text: String) = docks().apply { load(text) }.apply { defaultSizes = sizes }.let { listOf(it.leftWidth, it.rightWidth, it.bottomHeight) }
        val docks = docks()
        assertEquals(listOf(264.dp, 313.dp, 200.dp), reopened(docks.save()), "none dragged")
        docks.rightWidth = 500.dp
        assertEquals(listOf(264.dp, 500.dp, 200.dp), reopened(docks.save()))
        assertEquals(listOf(264.dp, 500.dp, 200.dp), reopened(docks().apply { load(docks.save()) }.save()), "saved again by the next run")
        // Dragged to just what panes began with once, it is the person's.
        docks.leftWidth = 320.dp
        assertEquals(listOf(320.dp, 500.dp, 200.dp), reopened(docks.save()))
        // As hosts wrote it that knew no more than the sizes themselves.
        fun before(line: String) = docks.save().lines().joinToString("\n") { if (it.startsWith("sizes")) line else it }
        assertEquals(listOf(264.dp, 313.dp, 200.dp), reopened(before("sizes 320.0 370.0 230.0")))
        assertEquals(listOf(264.dp, 412.5.dp, 200.dp), reopened(before("sizes 320.0 412.5 230.0")))
    }

    @Test
    fun aProgramsSplitsHoldUntilThePersonDragsThem() {
        val sizes = DockSizes(leftSplit = 0.52f, bottomSplit = 0.95f)
        fun reopened(text: String) = docks().apply { load(text) }.apply { defaultSizes = sizes }.let { listOf(it.leftSplit, it.rightSplit, it.bottomSplit) }
        val docks = docks()
        assertEquals(listOf(0.52f, 0.36f, 0.88f), reopened(docks.save()), "none dragged, and no half without room")
        docks.leftSplit = 0.5f
        assertEquals(listOf(0.5f, 0.36f, 0.88f), reopened(docks.save()))
        // As hosts wrote it that knew no more than the splits themselves.
        fun before(line: String) = docks.save().lines().joinToString("\n") { if (it.startsWith("splits")) line else it }
        assertEquals(listOf(0.52f, 0.36f, 0.88f), reopened(before("splits 0.5 0.36 0.5")))
        assertEquals(listOf(0.52f, 0.4f, 0.88f), reopened(before("splits 0.5 0.4 0.5")))
        docks.resetSplit(Pane.LEFT)
        docks.leftWidth = 500.dp
        docks.resetSize(Pane.LEFT)
        docks.defaultSizes = sizes
        assertEquals(0.52f to Docks.DEFAULT_LEFT, docks.leftSplit to docks.leftWidth)
    }

    @Test
    fun theBandOfAnEmptyLeftPaneEndsOverABottomPaneThatRunsUnderIt() {
        val docks = docks()
        docks.moveTo(tree, Dock.RIGHT)
        val geometry = DockGeometry<Sample>().apply {
            workspace = Rect(0f, 0f, 1000f, 600f)
            this.docks[Dock.BOTTOM] = Rect(0f, 400f, 800f, 600f)
        }
        fun drop(y: Float) = docks.dropAt(Offset(30f, y), geometry, 72f, 34f, properties).dock
        assertEquals(Dock.LEFT, drop(500f))
        geometry.bottomUnderLeft = true
        assertEquals(Dock.LEFT, drop(300f))
        assertEquals(Dock.BOTTOM, drop(500f))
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
