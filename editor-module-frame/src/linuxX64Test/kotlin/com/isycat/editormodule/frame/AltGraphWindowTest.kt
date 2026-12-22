@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.frame.x11keys.test_press
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeout
import toolkit.ui.isAltGraph
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Keys as the X server sends them to a native window: AltGr is told from Ctrl and Alt held together (KeyEvent.isAltGraph). */
class AltGraphWindowTest {
    @Test
    fun altGraphIsToldFromCtrlAndAlt() {
        var failure: Throwable? = null
        var done = false
        var id = 0L
        val pressed = Channel<KeyEvent>(Channel.UNLIMITED)
        ComposeNativeFrames().window("AltGr", DpSize(200.dp, 100.dp), null, {}, { id = it.id.toLong() }) { quit ->
            val focus = remember { FocusRequester() }
            Box(Modifier.fillMaxSize().onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) pressed.trySend(it); true }.focusRequester(focus).focusable())
            LaunchedEffect(Unit) {
                try {
                    withFrameNanos {}
                    focus.requestFocus()
                    suspend fun press(ctrlAlt: Boolean, altGraph: Boolean): KeyEvent {
                        assertTrue(test_press(id.toULong(), "q", if (ctrlAlt) 1 else 0, if (altGraph) 1 else 0) != 0, "sent")
                        return withTimeout(20_000) { pressed.receive() }
                    }
                    val altGr = press(ctrlAlt = false, altGraph = true)
                    assertEquals(Key.Q, altGr.key)
                    assertTrue(altGr.isAltGraph, "AltGr")
                    assertFalse(altGr.isCtrlPressed, "AltGr is no Ctrl")
                    val ctrlAlt = press(ctrlAlt = true, altGraph = false)
                    assertEquals(Key.Q, ctrlAlt.key)
                    assertTrue(ctrlAlt.isCtrlPressed && ctrlAlt.isAltPressed, "Ctrl+Alt")
                    assertFalse(ctrlAlt.isAltGraph, "Ctrl+Alt is no AltGr")
                    done = true
                } catch (thrown: Throwable) {
                    failure = thrown
                } finally {
                    quit()
                }
            }
        }
        failure?.let { throw it }
        assertTrue(done, "the window's keys were read")
    }
}
