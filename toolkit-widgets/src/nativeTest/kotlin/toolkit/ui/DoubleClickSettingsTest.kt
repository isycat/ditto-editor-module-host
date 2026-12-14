package toolkit.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DoubleClickSettingsTest {
    @Test
    fun gsettingsAnswersParse() {
        assertEquals(400L, DoubleClickSettings.gsettings("uint32 400\n"))
        assertEquals(550L, DoubleClickSettings.gsettings("550"))
        assertNull(DoubleClickSettings.gsettings(""))
        assertNull(DoubleClickSettings.gsettings("No such schema"))
    }

    @Test
    fun gtkTakesItsTimeFromTheSettingsGroup() {
        assertEquals(650L, DoubleClickSettings.gtk("[Other]\ngtk-double-click-time=100\n[Settings]\ngtk-theme-name=Adwaita\ngtk-double-click-time = 650\n"))
        assertNull(DoubleClickSettings.gtk("[Settings]\ngtk-theme-name=Adwaita\n"))
    }

    @Test
    fun kdeTakesItsIntervalFromTheKdeGroup() {
        assertEquals(500L, DoubleClickSettings.kde("[General]\nDoubleClickInterval=1\n[KDE]\nDoubleClickInterval=500\n"))
        assertNull(DoubleClickSettings.kde("[KDE]\nSingleClick=false\n"))
    }
}
