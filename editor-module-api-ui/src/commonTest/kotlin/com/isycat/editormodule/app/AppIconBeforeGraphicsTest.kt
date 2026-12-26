package com.isycat.editormodule.app

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import toolkit.ui.Icons
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A program's window icon is made as its `main` begins, before any window has registered Compose's graphics
 * (EDITOR-126). Nothing in this module's native tests registers them, so making one here is as making it there.
 */
class AppIconBeforeGraphicsTest {
    @Test
    fun itIsMadeBeforeComposesGraphicsAreRegistered() {
        assertEquals(Size(256f, 256f), appIconPainter(Icons.File, Color.White).intrinsicSize)
    }
}
