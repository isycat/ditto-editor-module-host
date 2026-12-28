@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.frame.x11mouse.test_cover
import com.isycat.editormodule.frame.x11mouse.test_shown_at
import com.isycat.editormodule.frame.x11mouse.test_uncover
import kotlinx.coroutines.delay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * A window that another covered shows its interface once uncovered, though nothing in it changed: with no compositor,
 * as on the tests' display, X11 keeps nothing of what is covered and asks the window for it.
 */
class UncoveredWindowTest {
    @Test
    fun aWindowUncoveredShowsItsInterfaceWithNothingChangedInIt() {
        var stood: IntOffset? = null
        var covered = 0
        var uncovered = 0
        runWindow("Uncovered", DpSize(400.dp, 300.dp), null) { window ->
            Box(Modifier.fillMaxSize().background(Color.Red))
            LaunchedEffect(Unit) {
                // Away from the window, so uncovering it brings no pointer into it.
                TestMouse.put(IntOffset(WIDTH - 1, HEIGHT - 1))
                stood = within { red() }
                stood?.let { at ->
                    delay(SETTLED_MS)
                    val cover = test_cover(WIDTH, HEIGHT)
                    delay(SETTLED_MS)
                    covered = test_shown_at(at.x, at.y)
                    test_uncover(cover)
                    within { at.takeIf { test_shown_at(it.x, it.y) == RED } }
                    uncovered = test_shown_at(at.x, at.y)
                }
                window.quit()
            }
        }
        println("UncoveredWindowTest: at $stood, covered ${covered.toString(16)}, uncovered ${uncovered.toString(16)}")
        assertNotNull(stood, "the window showed")
        assertEquals(GREEN, covered, "the window is covered")
        assertEquals(RED, uncovered, "the window is uncovered")
    }

    /** Somewhere the display shows the window. */
    private fun red(): IntOffset? {
        for (y in 50 until HEIGHT step 100) for (x in 50 until WIDTH step 100) if (test_shown_at(x, y) == RED) return IntOffset(x, y)
        return null
    }

    private suspend fun <T : Any> within(look: () -> T?): T? {
        repeat(100) { look()?.let { return it }; delay(50) }
        return null
    }

    private companion object {
        /** The size of the display a build's tests open windows on (HeadlessDisplay). */
        const val WIDTH = 1920
        const val HEIGHT = 1080
        const val SETTLED_MS = 700L
        const val RED = 0xFF0000
        const val GREEN = 0x00FF00
    }
}
