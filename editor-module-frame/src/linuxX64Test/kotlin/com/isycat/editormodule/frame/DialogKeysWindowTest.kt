@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.frame.x11keys.test_press
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A dialog's keys as the X server sends them: its own, and none of them the window's it is over. */
class DialogKeysWindowTest {
    private var open by mutableStateOf(true)
    private val keys = ArrayList<String>()

    @Test
    fun keysAreTheDialogsUntilEscapeClosesIt() {
        var failure: Throwable? = null
        runWindow("Program", DpSize(640.dp, 480.dp), null) { window ->
            Box(Modifier.fillMaxSize().onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) keys += "program ${it.key == Key.A}"; false })
            if (open) LocalFrameWindows.current.Dialog("Settings", DpSize(500.dp, 400.dp), Color.Black, resizable = true, onClose = { open = false },
                onPreviewKey = { if (it.type == KeyEventType.KeyDown) keys += "dialog ${it.key == Key.A}"; false }) { Box(it) }
            LaunchedEffect(Unit) {
                CoroutineScope(NativeDesktop.mainThread).launch {
                    try {
                        waitFor("dialog") { NativeDialogs.windows.isNotEmpty() }
                        delay(300)
                        val dialog = NativeDialogs.windows.single().parent.toULong()
                        assertTrue(test_press(dialog, "a", 0, 0) != 0, "sent")
                        waitFor("its key") { keys.isNotEmpty() }
                        // One the server still gives the window under it, as where no window manager moves the keyboard.
                        assertTrue(test_press(NativeDesktop.mainId, "a", 0, 0) != 0, "sent")
                        delay(200)
                        assertEquals(listOf("dialog true"), keys)
                        assertTrue(test_press(dialog, "Escape", 0, 0) != 0, "sent")
                        waitFor("its closing") { NativeDialogs.windows.isEmpty() }
                        assertEquals(false, open)
                    } catch (thrown: Throwable) {
                        failure = thrown
                    } finally {
                        window.quit()
                    }
                }
            }
        }
        failure?.let { throw it }
    }

    private suspend fun waitFor(what: String, ready: () -> Boolean) {
        withTimeoutOrNull(10_000) { while (!ready()) delay(5) } ?: error("no $what in 10 s: $keys")
    }
}
