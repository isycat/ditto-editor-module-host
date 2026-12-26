package toolkit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoTheme
import com.isycat.compose.ditto.Elevation
import com.isycat.compose.ditto.Floating
import com.isycat.compose.ditto.Scheme
import com.isycat.compose.ditto.Suggestion
import com.isycat.compose.ditto.SuggestionList
import com.isycat.compose.ditto.floating
import com.isycat.compose.ditto.outerShadow
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.Bitmap

/** What the design's floating parts keep between frames, their shadows and laid out rows, never shows once it is out of date, on every system. */
class FloatingPartsTest {
    /** A part's state, each of which is drawn after the one before it, and on its own. */
    private data class Shown(val scheme: Scheme = Scheme.Dark, val size: IntSize = IntSize(120, 60), val kind: Floating = Floating.Menu, val typed: String = "", val lit: Int = 0)

    @Test
    fun aPartThatChangesWhileItIsOpenIsDrawnAsOneOpenedSo() {
        val states = listOf(
            Shown(), Shown(size = IntSize(240, 60)), Shown(size = IntSize(240, 200)), Shown(size = IntSize(24, 20)),
            Shown(Scheme.Light, IntSize(24, 20)), Shown(Scheme.Light, IntSize(240, 200)), Shown(size = IntSize(240, 200)),
            Shown(kind = Floating.OneOff), Shown(Scheme.Light, kind = Floating.OneOff), Shown(kind = Floating.Tooltip), Shown(),
        )
        for (scale in listOf(1f, 1.5f, 2f)) changing(states, scale) { shown ->
            Box(Modifier.padding(60.dp).size(shown.size.width.dp, shown.size.height.dp).floating(shown.kind))
        }
    }

    @Test
    fun suggestionsTypedAtAreDrawnAsOnesOpenedSo() {
        val names = listOf("example", "exact", "extent", "index", "next", "text")
        val states = listOf(
            Shown(), Shown(typed = "e"), Shown(typed = "ex"), Shown(typed = "ex", lit = 1), Shown(Scheme.Light, typed = "ex", lit = 1),
            Shown(Scheme.Light, typed = "ext"), Shown(typed = "ext"), Shown(typed = "ex"), Shown(),
        )
        for (scale in listOf(1f, 1.5f)) changing(states, scale) { shown ->
            SuggestionList(names.filter { shown.typed in it }.map { Suggestion(it, "detail") }, shown.lit, {}, Modifier.padding(30.dp), typed = shown.typed)
        }
    }

    @Test
    fun aKeptShadowIsAsTheOneBlurredWhole() {
        val rounded = RoundedCornerShape(16.dp)
        // The same outline as a path, whose shadow is not kept but drawn by Compose.
        val path = GenericShape { size, _ -> addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(16f))) }
        for (elevation in listOf(Elevation.Panel, Elevation.Popup)) for (size in listOf(IntSize(40, 36), IntSize(240, 60), IntSize(240, 200))) {
            val pictures = listOf<Shape>(rounded, path).map { shape ->
                Scene(1f) { Box(Modifier.padding(60.dp).size(size.width.dp, size.height.dp).outerShadow(elevation, shape)) }.use { it.picture() }
            }
            val most = pictures[0].indices.maxOf { abs((pictures[0][it].toInt() and 0xFF) - (pictures[1][it].toInt() and 0xFF)) }
            assertTrue(most <= 2, "$elevation at $size is $most of 255 from the shadow blurred whole")
        }
        val ground = Scene(1f) { }.use { it.picture() }
        val shadow = Scene(1f) { Box(Modifier.padding(60.dp).size(240.dp, 60.dp).outerShadow(Elevation.Popup, rounded)) }.use { it.picture() }
        assertTrue(ground.indices.any { ground[it] != shadow[it] }, "a shadow is drawn")
    }

    @Test
    fun aFloatingPartKeepsPressesFromWhatIsUnderItAndLeavesThoseBesideIt() {
        var under = 0
        var on = 0
        for (kind in Floating.entries) for (scale in listOf(1f, 1.5f)) {
            under = 0
            on = 0
            Scene(scale) {
                Box(Modifier.fillMaxSize().clickable { under++ })
                Box(Modifier.padding(60.dp).size(120.dp, 60.dp).floating(kind)) { Box(Modifier.size(30.dp).clickable { on++ }) }
            }.use { scene ->
                scene.click(150f, 90f)
                assertEquals(0 to 0, under to on, "a press on a blank place of $kind at scale $scale")
                scene.click(75f, 75f)
                assertEquals(0 to 1, under to on, "a press on what lies on $kind")
                for ((x, y) in listOf(50f to 90f, 190f to 90f, 120f to 50f, 120f to 130f)) scene.click(x, y)
                assertEquals(4 to 1, under to on, "presses beside $kind, where its shadow falls")
            }
        }
    }

    @Test
    fun aPressBesideAnOpenMenuClosesItAndOneOnItsBlankPlaceDoesNot() {
        for (scale in listOf(1f, 1.5f)) {
            var open by mutableStateOf(true)
            Scene(scale) {
                Box(Modifier.fillMaxSize())
                Box(Modifier.padding(60.dp).size(20.dp)) {
                    if (open) Popup(onDismissRequest = { open = false }, properties = PopupProperties(focusable = true)) { Box(Modifier.size(120.dp, 60.dp).floating(Floating.Menu)) }
                }
            }.use { scene ->
                scene.click(150f, 90f)
                assertEquals(true, open, "open after a press on it")
                scene.click(300f, 200f)
                assertEquals(false, open, "open after a press beside it")
            }
        }
    }

    private fun changing(states: List<Shown>, scale: Float, part: @Composable (Shown) -> Unit) {
        var now by mutableStateOf(states.first())
        Scene(scale, { now.scheme }) { part(now) }.use { open ->
            for (state in states) {
                now = state
                val fresh = Scene(scale, { state.scheme }) { part(state) }.use { it.picture() }
                val changed = open.picture()
                assertEquals(0, fresh.indices.count { fresh[it] != changed[it] }, "bytes that differ at scale $scale once it is $state")
            }
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private class Scene(private val scale: Float, scheme: () -> Scheme = { Scheme.Dark }, content: @Composable () -> Unit) : AutoCloseable {
        private var time = 0L
        private val scene = ImageComposeScene((400 * scale).toInt(), (340 * scale).toInt(), Density(scale), Dispatchers.Unconfined) {
            DittoTheme(scheme()) { Box(Modifier.fillMaxSize().background(Ditto.colors.surface)) { content() } }
        }

        /** The scene once whatever moves has come to rest. */
        fun picture(): ByteArray {
            repeat(4) {
                scene.render(time)
                time += 1_000_000_000
            }
            return Bitmap.makeFromImage(scene.render(time)).readPixels()!!
        }

        /** A click at ([x], [y]), in dp, as a mouse gives it. */
        fun click(x: Float, y: Float) {
            for ((type, buttons) in listOf(PointerEventType.Move to PointerButtons(), PointerEventType.Press to PointerButtons(isPrimaryPressed = true), PointerEventType.Release to PointerButtons())) {
                scene.render(time)
                scene.sendPointerEvent(
                    type, Offset(x * scale, y * scale), timeMillis = time / 1_000_000, buttons = buttons,
                    button = PointerButton.Primary.takeIf { type != PointerEventType.Move },
                )
                time += 50_000_000
            }
            scene.render(time)
            time += 1_000_000_000
        }

        override fun close() = scene.close()
    }
}
