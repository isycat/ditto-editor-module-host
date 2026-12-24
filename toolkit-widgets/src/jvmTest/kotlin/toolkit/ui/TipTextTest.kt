package toolkit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A tip's box: one line as long as it is readable, a longer tip broken into lines (EDITOR-55). */
@OptIn(ExperimentalTestApi::class)
class TipTextTest {
    private val long = "Baut die Beleuchtung der ganzen Szene neu, mit allen Lichtern, die sich nicht bewegen, und legt sie neben der Szene ab. ".repeat(3).trim()

    @Test
    fun aLongTipBreaksIntoLines() = runComposeUiTest {
        setContent {
            EditorTheme {
                Column {
                    Box(Modifier.testTag("short")) { TipText("Speichern (Strg+S)") }
                    Box(Modifier.testTag("sentence")) { TipText("Lässt den Befehl ohne Tasten; sein Menü führt ihn weiter aus") }
                    Box(Modifier.testTag("long")) { TipText(long) }
                    Box(Modifier.width(200.dp).testTag("narrow")) { TipText(long) }
                    Box(Modifier.width(700.dp).testTag("given")) { TipText(long, wrap = true) }
                }
            }
        }
        fun box(tag: String) = onNodeWithTag(tag).getUnclippedBoundsInRoot()
        val line = box("short").height
        assertEquals(line, box("sentence").height, "a tip of a sentence stays on its line")
        assertTrue(box("sentence").width > box("short").width, "each as wide as its words")
        assertTrue(box("long").width <= 480.dp && box("long").height > line * 2, "a long one is ${box("long")}")
        assertTrue(box("narrow").height > box("long").height, "and takes more lines with less room")
        assertTrue(box("given").height < box("long").height, "one told to wrap takes the room it is given")
    }

    @Test
    fun aTipIsNoWiderThanItsWindow() {
        var size = IntSize.Zero
        val scene = ImageComposeScene(300, 400, Density(1f)) {
            EditorTheme {
                InWindow.Tip(DpOffset(0.dp, 18.dp), Offset(250f, 20f), onStray = {}) { Box(Modifier.onSizeChanged { size = it }) { TipText(long) } }
            }
        }
        try {
            repeat(3) { scene.render(it * 16_000_000L).close() }
        } finally {
            scene.close()
        }
        assertTrue(size.width in 1..300 && size.height in 1..400, "the tip is $size")
    }
}
