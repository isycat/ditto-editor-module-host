package toolkit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test

/**
 * A text field on a canvas that pans as it is laid out, as a graph's card shows: its text stays in it. A layer that reads
 * derived state in its block, as the field's once did to hide text cut short, may take on the canvas's own offset.
 */
@OptIn(ExperimentalTestApi::class)
class FieldInMovedLayerTest {
    private fun picture(pannedAsPlaced: Boolean): IntArray {
        var out = IntArray(0)
        runComposeUiTest {
            var pan by mutableFloatStateOf(if (pannedAsPlaced) 0f else 60f)
            setContent {
                EditorTheme {
                    Box(Modifier.testTag("canvas").size(300.dp, 60.dp)) {
                        Box(Modifier.size(300.dp, 60.dp).graphicsLayer { translationX = pan }) {
                            Box(Modifier.size(1.dp).onPlaced { pan = 60f })
                            Row { repeat(3) { TextInput("0", {}, Modifier.width(60.dp)) } }
                        }
                    }
                }
            }
            waitForIdle()
            val map = onNodeWithTag("canvas").captureToImage().toPixelMap()
            out = IntArray(map.width * map.height) { map[it % map.width, it / map.width].hashCode() }
        }
        return out
    }

    @Test
    fun itsTextStaysInItAsTheCanvasPans() = assertSamePictures("a canvas panned as it is placed", 300) { panned -> picture(panned) }
}
