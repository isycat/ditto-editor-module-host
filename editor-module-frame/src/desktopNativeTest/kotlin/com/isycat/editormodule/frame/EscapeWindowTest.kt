package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.isycat.compose.ditto.Pick
import com.isycat.compose.ditto.PickGroup
import com.isycat.compose.ditto.PickerGrid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.ui.EditorTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** Escape pressed on the system's own keyboard closes the popup of a native window that leaves it unused, one at each press. */
class EscapeWindowTest {
    /** What is open, each over those before it. */
    private var open by mutableStateOf(listOf("under", "over"))
    private var dialog by mutableStateOf(false)
    private var inDialog by mutableStateOf(true)

    /** A program's own popup, which closes only as Compose's popups do: its search leaves Escape once it is empty. */
    @Composable
    private fun Elements(onClose: () -> Unit) = Popup(onDismissRequest = onClose, properties = PopupProperties(focusable = true)) {
        EditorTheme { PickerGrid(listOf(PickGroup("", listOf(Pick(1, "Soft") {}))), {}, "Search", Modifier.width(280.dp), focused = true, height = 200.dp) }
    }

    @Test
    fun anEscapeNothingUsedClosesThePopupOpenedLast() {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        var failure: Throwable? = null
        runWindow("Program", DpSize(640.dp, 480.dp), null) { window ->
            Box(Modifier.fillMaxSize()) {
                BasicText("Behind")
                for (name in open) androidx.compose.runtime.key(name) { Elements { open -= name } }
            }
            if (dialog) LocalFrameWindows.current.Dialog("Settings", DpSize(500.dp, 400.dp), Color.Black, resizable = true, onClose = { dialog = false }, onPreviewKey = { false }) {
                Box(it) { if (inDialog) Elements { inDialog = false } }
            }
            LaunchedEffect(Unit) {
                CoroutineScope(NativeDesktop.mainThread).launch {
                    try {
                        // The keyboard comes with the window, once the system has it there.
                        waitFor("the window") { window.texts().any { it.text == "Behind" } }
                        delay(500)
                        awaitKeyboard()
                        escape()
                        waitFor("the closing of the one opened last") { open == listOf("under") }
                        escape()
                        waitFor("the closing of the other") { open.isEmpty() }
                        // With none open it is nobody's.
                        escape()
                        dialog = true
                        waitFor("the dialog") { NativeDialogs.windows.isNotEmpty() }
                        delay(500)
                        escape()
                        waitFor("the closing of the dialog's popup") { !inDialog }
                        delay(200)
                        assertEquals(true, dialog, "the dialog stays")
                        escape()
                        waitFor("the dialog's closing") { !dialog }
                    } catch (thrown: Throwable) {
                        failure = thrown
                    } finally {
                        endWindow(window.quit)
                    }
                }
            }
        }
        failure?.let { throw it }
    }

    private suspend fun escape() {
        TestKeys.escape(true)
        delay(50)
        TestKeys.escape(false)
        delay(150)
    }

    private suspend fun waitFor(what: String, ready: () -> Boolean) {
        withTimeoutOrNull(10_000) { while (!ready()) delay(5) } ?: error("no $what in 10 s: open $open, dialog $dialog, its popup $inDialog")
    }
}
