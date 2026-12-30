package com.isycat.editormodule.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.isycat.editormodule.extension.PanelSide
import com.isycat.editormodule.host.OverPanel
import com.isycat.editormodule.host.OverPanels
import com.isycat.editormodule.host.OverPlace
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** What stands in the view's corner goes beside the right panels where they ask for the height above it ([OverPanelColumn]). */
class OverPanelColumnTest {
    private val icon = toolkit.ui.Icons.File
    private val asks = mutableStateMapOf<String, Int>()
    private val drawn = mutableMapOf<String, Rect>()
    private var tall by mutableStateOf(600)

    private fun panel(id: String, side: PanelSide, bottom: Boolean = false) = OverPanel(id, { id }, icon, OverPlace(side, collapsed = false, width = 200.dp, bottom = bottom))

    private fun stands(name: String) = Modifier.onGloballyPositioned { drawn[name] = Rect(it.positionInRoot(), it.size.toSize()) }

    @Composable
    private fun Columns(panels: OverPanels) {
        Row(Modifier.width(800.dp).height((tall + 32).dp).background(Color(0xFF20242C)).padding(16.dp)) {
            PanelSide.entries.filter { it == PanelSide.LEFT || it == PanelSide.RIGHT }.forEach { side ->
                if (side == PanelSide.RIGHT) Spacer(Modifier.weight(1f))
                OverPanelColumn(side, panels, 8.dp, bottom = { Box(stands("foot $side").size(40.dp).background(Color(0xFFB8A6FF))) }) {
                    Column(stands(it.id).weight(1f, fill = false).width(200.dp).background(Color(0xFF3A4150)).verticalScroll(rememberScrollState())) {
                        Spacer(Modifier.height((asks[it.id] ?: 0).dp))
                    }
                }
            }
        }
    }

    private var scene: ImageComposeScene? = null

    private fun show(vararg shown: OverPanel) {
        val panels = OverPanels(shown.toList(), null)
        scene = ImageComposeScene(800, 632, Density(1f)) {
            Columns(panels)
        }
        settle()
    }

    private var frame = 0L

    private fun settle(frames: Int = 4) = repeat(frames) { scene!!.render(frame++ * 16_000_000L) }

    private fun picture(name: String) = System.getenv("FRAME_PICTURES")?.let {
        File(it).mkdirs()
        File(it, "$name.png").writeBytes(scene!!.render(frame * 16_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
    }

    @AfterTest
    fun close() {
        scene?.close()
    }

    private val corner = Rect(744f, 576f, 784f, 616f)
    private val beside = Rect(536f, 576f, 576f, 616f)

    @Test
    fun itStandsInTheCornerWhileThePanelsFitAboveIt() {
        asks["a"] = 300
        asks["b"] = 228
        show(panel("a", PanelSide.RIGHT), panel("b", PanelSide.RIGHT))
        assertEquals(corner, drawn["foot RIGHT"])
        // The most that fits: 8 over the first, between them, and over the corner.
        assertEquals(Rect(584f, 24f, 784f, 324f), drawn["a"])
        assertEquals(Rect(584f, 332f, 784f, 560f), drawn["b"])
        picture("fits")
        asks["b"] = 1000
        settle()
        assertEquals(beside, drawn["foot RIGHT"])
        assertEquals(Rect(584f, 24f, 784f, 316f), drawn["a"])
        assertEquals(Rect(584f, 324f, 784f, 616f), drawn["b"], "down to the column's end")
        picture("beside")
        asks["b"] = 100
        settle()
        assertEquals(corner, drawn["foot RIGHT"])
        tall = 440
        settle()
        assertEquals(beside.translate(0f, -160f), drawn["foot RIGHT"], "a smaller window")
    }

    @Test
    fun whatAShortPanelLeavesGoesToATallOne() {
        asks["tall"] = 1000
        asks["short"] = 60
        show(panel("tall", PanelSide.RIGHT), panel("short", PanelSide.RIGHT, bottom = true))
        assertEquals(beside, drawn["foot RIGHT"])
        assertEquals(Rect(584f, 24f, 784f, 548f), drawn["tall"])
        assertEquals(Rect(584f, 556f, 784f, 616f), drawn["short"])
    }

    @Test
    fun panelsWithNoRoomForThreeRowsEachScrollAsOne() {
        val ids = listOf("a", "b", "c", "d", "e")
        ids.forEach { asks[it] = 132 }
        show(*ids.map { panel(it, PanelSide.RIGHT) }.toTypedArray())
        assertEquals(beside, drawn["foot RIGHT"])
        assertEquals(Rect(584f, 24f, 784f, 156f), drawn["a"])
        picture("scrolls")
        // 5 of 132 and the gaps are 700, in 600.
        // A turn of the wheel runs partly by the machine's own clock, so a slow one gets there after more frames.
        var turns = 0
        while (turns++ < 5 || drawn["e"]!!.bottom != 616f && turns < 50) {
            scene!!.sendPointerEvent(PointerEventType.Scroll, Offset(700f, 350f), Offset(0f, 5f), timeMillis = frame * 16)
            settle(20)
        }
        assertEquals(616f, drawn["e"]!!.bottom)
        assertEquals(-76f, drawn["a"]!!.top)
        assertEquals(beside, drawn["foot RIGHT"])
        asks.keys.toList().forEach { asks[it] = 40 }
        settle()
        assertEquals(24f, drawn["a"]!!.top)
    }

    @Test
    fun theMiddleButtonScrollsThemAsOneToo() {
        val ids = listOf("a", "b", "c", "d", "e")
        ids.forEach { asks[it] = 132 }
        show(*ids.map { panel(it, PanelSide.RIGHT) }.toTypedArray())
        fun middle(type: PointerEventType, y: Float, held: Boolean) {
            scene!!.sendPointerEvent(type, Offset(700f, y), timeMillis = frame * 16, buttons = PointerButtons(isTertiaryPressed = held), button = PointerButton.Tertiary.takeIf { type != PointerEventType.Move })
            settle()
        }
        middle(PointerEventType.Move, 350f, false)
        middle(PointerEventType.Press, 350f, true)
        middle(PointerEventType.Move, 500f, true)
        settle(120)
        assertEquals(616f, drawn["e"]!!.bottom, "down to their end")
        middle(PointerEventType.Move, 100f, true)
        settle(120)
        assertEquals(24f, drawn["a"]!!.top, "and back up")
        middle(PointerEventType.Release, 100f, false)
        middle(PointerEventType.Move, 500f, false)
        settle(60)
        assertEquals(24f, drawn["a"]!!.top, "let go, it ends")
    }

    @Test
    fun theLeftPanelsAlwaysEndAboveIt() {
        asks["a"] = 1000
        show(panel("a", PanelSide.LEFT))
        assertEquals(Rect(16f, 576f, 56f, 616f), drawn["foot LEFT"])
        assertEquals(Rect(16f, 24f, 216f, 568f), drawn["a"])
        assertEquals(corner, drawn["foot RIGHT"], "with no panels at the right")
    }
}
