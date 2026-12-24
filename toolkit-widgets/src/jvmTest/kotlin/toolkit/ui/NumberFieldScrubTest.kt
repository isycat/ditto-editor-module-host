package toolkit.ui

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals

/** How far a press on a number moves before it scrubs, a step for each 4 dp after that, by what presses it (EDITOR-24): less, and it is a click, which types. */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class NumberFieldScrubTest {
    /** Whether it scrubbed, and whether it has the keyboard after. */
    private data class Ended(val scrubbed: Boolean, val typing: Boolean)

    private class Pressed(val scene: ImageComposeScene, val type: PointerType, val density: Float, val scrubs: () -> Int, val typing: () -> Boolean) {
        private var time = 0L

        private fun send(event: PointerEventType, x: Float, y: Float, down: Boolean) {
            time += 16
            // A pen and a mouse hold a button as they press, as the host's windows say; a finger has none.
            val held = type != PointerType.Touch
            scene.sendPointerEvent(
                event, listOf(ComposeScenePointer(PointerId(0), Offset(x * density, y * density), pressed = down, type = type)), timeMillis = time,
                buttons = PointerButtons(isPrimaryPressed = down && held), button = PointerButton.Primary.takeIf { held && event != PointerEventType.Move },
            )
            scene.render(time * 1_000_000)
        }

        /** Pressed in the field's box, moved through [path] (across and down, from the press) and let go. */
        fun drag(vararg path: Pair<Float, Float>): Ended {
            val before = scrubs()
            send(PointerEventType.Press, 170f, 13f, true)
            for ((x, y) in path) send(PointerEventType.Move, 170f + x, 13f + y, true)
            val last = path.lastOrNull() ?: (0f to 0f)
            send(PointerEventType.Release, 170f + last.first, 13f + last.second, false)
            repeat(3) { time += 16; scene.render(time * 1_000_000) }
            return Ended(scrubs() > before, typing())
        }
    }

    private fun pressing(type: PointerType, density: Float = 1f, test: Pressed.() -> Unit) {
        var value by mutableStateOf(1.0)
        var scrubs = 0
        var focused = false
        ImageComposeScene((200 * density).toInt(), (60 * density).toInt(), Density(density), Dispatchers.Unconfined) {
            EditorTheme {
                NumberField(value, { value = it }, Modifier.width(200.dp).onFocusChangedWithin { focused = it }, onScrubStart = { scrubs++ }, onScrubEnd = {})
            }
        }.use { scene ->
            scene.render(0)
            Pressed(scene, type, density, { scrubs }, { focused }).test()
        }
    }

    private fun Modifier.onFocusChangedWithin(heard: (Boolean) -> Unit) = onFocusChanged { heard(it.hasFocus) }

    private val clicked = Ended(scrubbed = false, typing = true)
    private val scrubbed = Ended(scrubbed = true, typing = false)

    @Test
    fun aMouseScrubsPastThreePixels() {
        for (density in listOf(1f, 1.5f, 2f)) {
            pressing(PointerType.Mouse, density) { assertEquals(scrubbed, drag(1f to 0f, 2f to 0f, 3f to 0f, 4f to 0f, 7f to 0f), "right at $density") }
            pressing(PointerType.Mouse, density) { assertEquals(scrubbed, drag(-2f to 0f, -4f to 0f, -7f to 0f), "left at $density") }
        }
    }

    @Test
    fun aClickThatWobblesTypes() {
        for (density in listOf(1f, 1.5f, 2f)) {
            pressing(PointerType.Mouse, density) { assertEquals(clicked, drag()) }
            pressing(PointerType.Mouse, density) { assertEquals(clicked, drag(3f to 1f, 0f to 2f, -3f to -1f, 2f to 0f), "wobbled at $density") }
        }
    }

    @Test
    fun aPensTapMaySlideFurther() {
        for (type in listOf(PointerType.Stylus, PointerType.Eraser)) {
            pressing(type) { assertEquals(clicked, drag(4f to 1f, 8f to 1f), "$type") }
            pressing(type) { assertEquals(scrubbed, drag(4f to 0f, 9f to 0f, 12f to 0f), "$type") }
        }
    }

    @Test
    fun aFingerKeepsTheLongestWay() {
        pressing(PointerType.Touch) { assertEquals(clicked, drag(9f to 0f, 18f to 0f)) }
        pressing(PointerType.Touch) { assertEquals(scrubbed, drag(9f to 0f, 19f to 0f, 22f to 0f)) }
    }

    /** A drag in a number being typed in selects some of it, as it did. */
    @Test
    fun beingTypedInAShortDragIsTheTexts() = pressing(PointerType.Mouse) {
        assertEquals(clicked, drag())
        assertEquals(clicked, drag(-6f to 0f, -12f to 0f))
    }
}
