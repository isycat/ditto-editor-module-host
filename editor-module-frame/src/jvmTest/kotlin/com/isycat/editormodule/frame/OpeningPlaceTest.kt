package com.isycat.editormodule.frame

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import java.awt.EventQueue
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A window that opens maximised has its interface laid out only once it has opened maximised, never first at its size
 * before; one that opens restored at once. Its opening is told as the system tells it, on the window's thread.
 */
@OptIn(ExperimentalTestApi::class)
class OpeningPlaceTest {
    @Test
    fun aWindowOpeningMaximisedIsLaidOutOnlyOnceItHasOpened() = runComposeUiTest {
        var opened: (() -> Unit)? = null
        var closed = false
        var placed = false
        setContent {
            placed = rememberAtOpeningPlace(WindowState(WindowPlacement.Maximized), showing = false) { heard ->
                opened = heard
                AutoCloseable { closed = true }
            }
        }
        waitForIdle()
        assertFalse(placed, "its first frame, drawn before it shows at its size before it is maximised")
        EventQueue.invokeAndWait { assertNotNull(opened, "it listens for the window opening").invoke() }
        // The events queued as it opened, then the composition they change.
        EventQueue.invokeAndWait { }
        waitForIdle()
        assertTrue(placed, "opened maximised")
        assertTrue(closed, "it stops listening once laid out")
    }

    @Test
    fun aWindowAlreadyShownMaximisedIsLaidOutOnTheWindowsNextTurn() = runComposeUiTest {
        var placed = false
        setContent { placed = rememberAtOpeningPlace(WindowState(WindowPlacement.Maximized), showing = true) { error("not asked") } }
        EventQueue.invokeAndWait { }
        waitForIdle()
        assertTrue(placed)
    }

    @Test
    fun aWindowOpeningRestoredIsLaidOutAtOnce() = runComposeUiTest {
        var placed = false
        setContent { placed = rememberAtOpeningPlace(WindowState(WindowPlacement.Floating), showing = false) { error("not asked") } }
        waitForIdle()
        assertTrue(placed)
    }
}
