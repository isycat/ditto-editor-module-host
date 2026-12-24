@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.isycat.editormodule.frame.x11keys.test_class
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import toolkit.files.Product
import kotlin.test.Test
import kotlin.test.assertEquals

/** A native program's windows carry its class, which the desktop's task bar groups them by and finds its entry by (EDITOR-59). */
class WindowClassTest {
    private fun classOf(window: ULong): String? = memScoped {
        val text = allocArray<ByteVar>(256)
        if (test_class(window, text, 256) != 0) text.toKString() else null
    }

    @Test
    fun theWindowAndItsDialogsCarryTheProgramsClass() {
        runCatching { Product.start("testprod", "testco") }
        val classes = ArrayList<String?>()
        runWindow("Program", DpSize(640.dp, 480.dp), null) { window ->
            LocalFrameWindows.current.Dialog("Settings", DpSize(300.dp, 200.dp), Color.Black, resizable = true, onClose = {}, onPreviewKey = { false }) { Box(it) }
            LaunchedEffect(Unit) {
                withTimeoutOrNull(10_000) { while (NativeDialogs.windows.isEmpty()) delay(5) }
                classes += classOf(NativeDesktop.mainId)
                classes += NativeDialogs.windows.map { classOf(it.parent.toULong()) }
                window.quit()
            }
        }
        val program = "${Product.company}.test"
        assertEquals(listOf<String?>("$program/$program", "$program/$program"), classes)
    }
}
