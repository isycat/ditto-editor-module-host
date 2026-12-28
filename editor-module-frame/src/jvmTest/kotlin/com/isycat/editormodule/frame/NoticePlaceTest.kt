package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.Log
import com.isycat.editormodule.extension.EditorExtension
import com.isycat.editormodule.extension.EditorExtensionHost
import com.isycat.editormodule.extension.EditorModuleApi
import com.isycat.editormodule.extension.EditorPanel
import com.isycat.editormodule.extension.PanelPlace
import com.isycat.editormodule.extension.PanelSide
import com.isycat.editormodule.host.DesktopHost
import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.HostDocuments
import com.isycat.editormodule.host.HostExtensions
import com.isycat.editormodule.host.LocalPreferencesContent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import toolkit.ui.EditorTheme
import toolkit.ui.Label
import toolkit.ui.Notice
import toolkit.ui.clearOfNotice
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A window's notice stands in the middle of the whole window, whatever its panels, as far down as its program says ([HostBody]). */
@OptIn(ExperimentalTestApi::class)
class NoticePlaceTest {
    private class Side(override val id: String, override val side: PanelSide, private val marked: Boolean = false) : EditorPanel<PanelPlace> {
        override val title = id
        override val icon = toolkit.ui.Icons.File

        @Composable
        override fun Content(place: PanelPlace, modifier: Modifier) = if (marked) Box(modifier.clearOfNotice()) { Label("$id drawn") } else Label("$id drawn")
    }

    private class Sides(private vararg val panels: EditorPanel<PanelPlace>) : EditorExtension {
        override val id = "sides"
        override val name = "Sides"
        override val apiVersion = EditorModuleApi.VERSION
        override fun install(host: EditorExtensionHost) = panels.forEach { host.panel(it) }
    }

    private fun opened(vararg panels: EditorPanel<PanelPlace>) =
        HostDocuments("Notes", HostExtensions.of(listOf(Sides(*panels))), Log(), WindowDialogs, CoroutineScope(Dispatchers.Unconfined), platform = DesktopHost(Dispatchers.Unconfined))

    private fun ComposeUiTest.shows(state: HostDocuments, top: ((HostDocuments) -> Dp)? = null, width: Dp = 1000.dp, start: @Composable (HostDocuments) -> Unit = { Box(Modifier.fillMaxSize().testTag("free")) }) {
        val program = if (top == null) EditorProgram("notes", "Notes", start = start) else EditorProgram("notes", "Notes", noticeTop = top, start = start)
        setContent {
            CompositionLocalProvider(LocalPreferencesContent provides { Box(it.testTag("preferences")) }) {
                EditorTheme { Box(Modifier.size(width, 600.dp)) { HostScreen(state, program, null, {}) } }
            }
        }
        state.notice = Notice(SAID)
        waitForIdle()
    }

    private fun ComposeUiTest.said(): Rect = onNodeWithText(SAID).fetchSemanticsNode().boundsInRoot

    @Test
    fun aNoticeStandsInTheMiddleOfTheWindowWhateverItsPanels() {
        val places = listOf(emptyList(), listOf(Side("Left", PanelSide.LEFT)), listOf(Side("Right", PanelSide.RIGHT))).map { panels ->
            lateinit var at: Rect
            runComposeUiTest {
                val state = opened(*panels.toTypedArray())
                state.docks.leftWidth = 600.dp
                shows(state)
                at = said()
            }
            at
        }
        // The words stand left of the notice's close button, so its middle is known to within that.
        assertTrue(abs(places[0].center.x - 500f) <= 40f, "${places[0]} in the middle of the window")
        assertEquals(places[0], places[1], "beside a wide panel at the left")
        assertEquals(places[0], places[2], "beside a panel at the right")
    }

    @Test
    fun theProgramSaysHowFarDownItStands() {
        var from = 0f
        runComposeUiTest {
            shows(opened())
            from = said().top
        }
        runComposeUiTest {
            var toolbar by mutableStateOf(40.dp)
            shows(opened(), { toolbar + 8.dp })
            assertEquals(from + 40f, said().top)
            toolbar = 0.dp
            waitForIdle()
            assertEquals(from, said().top, "it follows what the program says")
        }
    }

    private fun ComposeUiTest.free(): Rect = onNodeWithTag("free").fetchSemanticsNode().boundsInRoot

    /** Where it spans the window, what it would cover stands below it while it stays; a wide window's stands as it did. */
    @Test
    fun aNarrowWindowsContentStandsBelowANoticeThatStays() {
        for ((width, moves) in listOf(640.dp to true, 1000.dp to false)) runComposeUiTest {
            val state = opened()
            shows(state, width = width)
            val under = free()
            state.notice = null
            waitForIdle()
            val alone = free()
            assertEquals(moves, under.top > alone.top, "$under in a window $width wide, $alone without the notice")
            assertEquals(alone.bottom, under.bottom)
            state.notice = Notice(SAID, goes = true)
            waitForIdle()
            assertEquals(alone, free(), "one that goes by itself moves nothing")
            state.problem = "It could not be saved"
            waitForIdle()
            assertEquals(moves, free().top > alone.top, "what went wrong stays")
        }
    }

    @Test
    fun aNarrowWindowsNoticeKeepsItsPlaceAndIsClearOfTheContent() = runComposeUiTest {
        val state = opened()
        shows(state, width = 640.dp)
        val said = said()
        val under = free()
        assertTrue(said.bottom < under.top, "$said above $under")
        assertTrue(abs(said.center.x - 320f) <= 40f, "$said in the middle")
    }

    /** What is worked in at a document's top is never under a notice that stays, however wide the window; beside it, nothing moves. */
    @Test
    fun contentStandsBelowANoticeThatWouldCoverAMarkedPlace() = runComposeUiTest {
        val state = opened()
        var find by mutableStateOf(false)
        var side by mutableStateOf(Alignment.TopEnd)
        shows(state, start = {
            Box(Modifier.fillMaxSize().testTag("free")) { if (find) Box(Modifier.align(side).clearOfNotice().size(600.dp, 40.dp).testTag("find")) }
        })
        val alone = free()
        find = true
        waitForIdle()
        val under = onNodeWithTag("find").fetchSemanticsNode().boundsInRoot
        assertTrue(said().bottom < under.top, "${said()} above $under")
        assertEquals(alone.bottom, free().bottom)
        find = false
        waitForIdle()
        assertEquals(alone, free(), "the find panel closed")
        side = Alignment.BottomEnd
        find = true
        waitForIdle()
        assertEquals(alone, free(), "a panel at the bottom is clear of it")
        side = Alignment.TopEnd
        state.notice = Notice(SAID, goes = true)
        waitForIdle()
        assertEquals(alone, free(), "one that goes by itself moves nothing")
        state.notice = null
        waitForIdle()
        assertEquals(alone, free(), "nothing told")
    }

    /** What was worked on lately is the first thing the start page's right side has, where a wide window's notice would be over it. */
    @Test
    fun theStartPageStandsBelowANoticeThatStays() = runComposeUiTest {
        val state = opened()
        shows(state, width = 1100.dp, start = { HostStart(it, EditorProgram("notes", "Notes"), recentName = "Opened lately") })
        fun heading() = onNodeWithText("Opened lately").fetchSemanticsNode().boundsInRoot
        val under = heading()
        assertTrue(said().bottom < under.top, "${said()} above $under")
        state.notice = Notice(SAID, goes = true)
        waitForIdle()
        val alone = heading()
        assertTrue(alone.top < under.top, "one that goes by itself moves nothing")
        state.notice = null
        waitForIdle()
        assertEquals(alone, heading())
    }

    /** Behind Preferences the panels stay composed, and what is marked in them makes no room there. */
    @Test
    fun whatIsKeptOutOfSightMakesNoRoom() = runComposeUiTest {
        val state = opened(Side("Left", PanelSide.LEFT, marked = true))
        state.docks.leftWidth = 600.dp
        shows(state)
        assertTrue(said().bottom < onNodeWithText("Left drawn").fetchSemanticsNode().boundsInRoot.top, "in sight it does")
        state.openPreferences()
        waitForIdle()
        fun preferences() = onNodeWithTag("preferences").fetchSemanticsNode().boundsInRoot
        val under = preferences()
        state.notice = null
        waitForIdle()
        assertEquals(preferences(), under)
    }

    /** Set further down it is under the program's own toolbar, which stays where it is. */
    @Test
    fun aNoticeTheProgramPlacesMovesNothing() = runComposeUiTest {
        val state = opened()
        shows(state, { 48.dp }, 640.dp)
        val under = free()
        state.notice = null
        waitForIdle()
        assertEquals(free(), under)
    }

    private companion object {
        const val SAID = "Exported 4 files to the project's own directory"
    }
}
