@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.frame.x11keys.test_title
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.Test
import kotlin.test.assertEquals

/** Every native window's title is there in UTF-8, as desktops read it for their task bars, a dash or another script in it whole (EDITOR-82). */
class WindowTitleTest {
    private fun titleOf(window: ULong): String? = memScoped {
        val text = allocArray<ByteVar>(1024)
        if (test_title(window, text, 1024) != 0) text.toKString() else null
    }

    @Test
    fun everyWindowsTitleIsWholeAsItOpensAndAsItChanges() {
        val titles = ArrayList<String?>()
        runWindow("Feature tour — Notes", DpSize(640.dp, 480.dp), null) { window ->
            LocalFrameWindows.current.Dialog("Réglages — 設定", DpSize(300.dp, 200.dp), Color.Black, resizable = true, onClose = {}, onPreviewKey = { false }) { Box(it) }
            LaunchedEffect(Unit) {
                withTimeoutOrNull(10_000) { while (NativeDialogs.windows.isEmpty()) delay(5) }
                // Opened outside a frame, as the frame opens its own.
                CoroutineScope(NativeDesktop.mainThread).launch {
                    val dialog = NativeDialogs.windows.single()
                    val look = BesideLook("Консоль — ün", DpSize(300.dp, 200.dp), null, null, null, IntOffset.Zero, false, Color.Black, Color.White, Color.Black)
                    val beside = NativeDesktop.beside(look, onCloseRequest = {}) {}
                    val all = listOf(NativeDesktop.mainId, dialog.parent.toULong(), beside.parent.toULong())
                    titles += all.map(::titleOf)
                    window.entitle("Level 1 — Notes")
                    dialog.entitle("Sure…?")
                    beside.entitle("Jeu — été")
                    titles += all.map(::titleOf)
                    beside.close()
                    window.quit()
                }
            }
        }
        assertEquals(
            listOf<String?>("Feature tour — Notes", "Réglages — 設定", "Консоль — ün", "Level 1 — Notes", "Sure…?", "Jeu — été"), titles,
        )
    }
}
