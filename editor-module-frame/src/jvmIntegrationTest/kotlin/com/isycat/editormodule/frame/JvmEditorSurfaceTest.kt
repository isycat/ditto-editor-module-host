package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.sun.jna.Native
import java.awt.Canvas
import java.awt.EventQueue
import java.awt.Frame
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import toolkit.ui.OffScreen

class JvmEditorSurfaceTest {
    private fun <T> awt(block: () -> T): T = FutureTask<T>(block).also { EventQueue.invokeLater(it) }.get(15, TimeUnit.SECONDS)

    @Test fun childRendersInTheParentAndFollowsTheTab() {
        check(!java.awt.GraphicsEnvironment.isHeadless()) { "Embedding needs the integration display" }
        val parent = awt {
            Frame().apply {
                isUndecorated = true
                add(Canvas())
                setBounds(OffScreen.spot, OffScreen.spot, 640, 480)
                isVisible = true
            }
        }
        val editor = JvmEditorSurface { Box(Modifier.fillMaxSize().background(Color.Red)) }
        try {
            val area = awt { EditorBounds(Native.getComponentID(parent.getComponent(0)), 42, 30, 360, 240, 1f) }
            val child = awt { editor.place(area); checkNotNull(editor.window) }
            val picture = awt { child.capture() }.get(15, TimeUnit.SECONDS)
            assertEquals(0xffff0000.toInt(), picture.getRGB(20, 20))
            awt {
                editor.place(null)
                assertFalse(child.window.isVisible)
                editor.place(area.copy(width = 450))
                assertTrue(child.window.isVisible)
                assertTrue(child === editor.window)
            }
            val resized = awt { child.capture() }.get(15, TimeUnit.SECONDS)
            assertTrue(resized.width > picture.width)
        } finally {
            awt { try { editor.close() } finally { parent.dispose() } }
        }
    }
}
