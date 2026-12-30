package toolkit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** The desktop's tips and popups are its own windows: with toolkit-ui on the class path, the widgets find them. */
class DesktopWidgetsTest {
    @Test
    fun theWidgetsShowTipsAndPopupsAsTheDesktopDoes() {
        assertIs<DesktopWidgets>(widgetPlatform)
    }

    /** As where its input is posted: the system's pointer is elsewhere. */
    @Test
    fun aTipStandsByThePointerItIsGiven() {
        var place: Offset? = null
        val scene = ImageComposeScene(400, 300, Density(1f)) {
            CompositionLocalProvider(LocalPointerOnScreen provides { java.awt.Point(0, 0) }) {
                EditorTheme {
                    Box(Modifier.offset(40.dp, 30.dp).size(200.dp)) {
                        widgetPlatform.Tip(DpOffset(0.dp, 18.dp), Offset(100f, 50f), onStray = {}) { Box(Modifier.size(20.dp).onGloballyPositioned { place = it.positionInWindow() }) }
                    }
                }
            }
        }
        try {
            repeat(3) { scene.render(it * 16_000_000L).close() }
        } finally {
            scene.close()
        }
        assertEquals(Offset(140f, 98f), place)
    }
}
