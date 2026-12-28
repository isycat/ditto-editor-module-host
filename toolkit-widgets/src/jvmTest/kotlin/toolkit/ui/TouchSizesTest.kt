package toolkit.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.Ditto
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The parts' sizes go by how wide the program's window opens, and by nothing else ([InterfaceLook.opens]). */
@OptIn(ExperimentalTestApi::class)
class TouchSizesTest {
    @AfterTest
    fun putBack() = InterfaceLook.opens(Dp.Infinity)

    private fun touchAt(width: Dp): Boolean {
        InterfaceLook.opens(width)
        var touch: Boolean? = null
        runComposeUiTest {
            setContent { EditorTheme { touch = Ditto.touch } }
            waitForIdle()
        }
        return checkNotNull(touch)
    }

    @Test
    fun aWindowUnder600WideHasThePhonesSizesAndAWiderOneTheDesktops() =
        assertEquals(listOf(true, true, false, false), listOf(390.dp, 599.dp, 600.dp, Dp.Infinity).map(::touchAt))
}
