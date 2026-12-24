package toolkit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.ButtonKind
import com.isycat.compose.ditto.DarkColors
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.DittoTheme
import com.isycat.compose.ditto.Field
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Panel
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.PropertyRows
import com.isycat.compose.ditto.Section
import com.isycat.compose.ditto.Switch
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.Bitmap

/** The ditto design's parts are built apart from the host, on a Compose and a Skia of their own: they draw on the host's, on every system. */
class DittoPartsTest {
    @Test
    fun theyDrawOnTheHostsCompose() {
        val scene = ImageComposeScene(400, 400, Density(1f), Dispatchers.Unconfined) {
            DittoTheme {
                Column(Modifier.fillMaxSize().background(Ditto.colors.surface)) {
                    Panel("Example item") {
                        Section("Size") {
                            PropertyRows {
                                PropertyRow("Width") { NumberField(12.0, {}, "Width", limits = Limits(0.0, 20.0)) }
                                PropertyRow("Name") { Field("Example", {}, "Name") }
                                PropertyRow("Shown") { Switch(true, {}, "Shown") }
                            }
                        }
                    }
                    Button("Apply", {}, kind = ButtonKind.Main)
                }
            }
        }
        try {
            scene.render(0)
            val pixels = Bitmap.makeFromImage(scene.render(1_000_000_000)).asComposeImageBitmap().toPixelMap()
            val drawn = (0 until 400).flatMap { y -> (0 until 400).map { x -> pixels[x, y].toArgb() } }.groupingBy { it }.eachCount()
            assertTrue((drawn[DarkColors.surface.toArgb()] ?: 0) > 1000, "the window's ground")
            assertTrue((drawn[DarkColors.primary.toArgb()] ?: 0) > 200, "the main button and the switch, in the accent")
            assertTrue(drawn.size > 50, "text, whose edges are of many shades: ${drawn.size}")
        } finally {
            scene.close()
        }
    }
}
