package toolkit.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.font.FontFamily
import com.isycat.compose.ditto.Ditto
import kotlin.test.Test
import kotlin.test.assertSame

/** A program reads the design's fonts again, as a check does that draws several of its windows: headings stay in their wide family. */
@OptIn(ExperimentalTestApi::class)
class FontsReadTwiceTest {
    private fun read() = useDittoFonts { file -> checkNotNull(javaClass.classLoader.getResourceAsStream("ditto-fonts/$file")).use { it.readBytes() } }

    @Test
    fun headingsStayWide() = runComposeUiTest {
        var heading: FontFamily? = null
        var panel: FontFamily? = null
        setContent {
            EditorTheme {
                heading = Ditto.type.headline.fontFamily
                panel = Ditto.type.panelTitle.fontFamily
            }
        }
        repeat(2) {
            read()
            waitForIdle()
            assertSame(interfaceFonts.sansWider, heading)
            assertSame(interfaceFonts.sansWide, panel)
        }
    }
}
