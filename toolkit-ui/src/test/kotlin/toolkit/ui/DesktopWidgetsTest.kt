package toolkit.ui

import kotlin.test.Test
import kotlin.test.assertIs

/** The desktop's tips and popups are its own windows: with toolkit-ui on the class path, the widgets find them. */
class DesktopWidgetsTest {
    @Test
    fun theWidgetsShowTipsAndPopupsAsTheDesktopDoes() {
        assertIs<DesktopWidgets>(widgetPlatform)
    }
}
