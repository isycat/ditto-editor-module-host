package toolkit.ui

import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import java.awt.GraphicsEnvironment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Run off the screen, as checks run the apps, nothing they open shows on a screen: the opening card, and every window
 * and dialog opened where [OffScreen.position] says; run as the person runs them, they open where they always did.
 */
class OffScreenTest {
    private fun <T> offScreen(running: Boolean, block: () -> T): T {
        val before = System.getProperty("toolkit.offScreen")
        System.setProperty("toolkit.offScreen", running.toString())
        try {
            return block()
        } finally {
            if (before == null) System.clearProperty("toolkit.offScreen") else System.setProperty("toolkit.offScreen", before)
        }
    }

    @Test
    fun windowsAndDialogsOpenWhereNoScreenShowsThemAsChecksRunTheApps() {
        offScreen(true) {
            assertEquals(WindowPosition(OffScreen.spot.dp, OffScreen.spot.dp), OffScreen.dialogPosition)
            assertEquals(WindowPosition(OffScreen.spot.dp, OffScreen.spot.dp), OffScreen.position(WindowPosition.PlatformDefault))
        }
        offScreen(false) {
            assertEquals(WindowPosition(Alignment.Center), OffScreen.dialogPosition)
            assertEquals(WindowPosition.PlatformDefault, OffScreen.position(WindowPosition.PlatformDefault))
        }
    }

    @Test
    fun theOpeningCardShowsOnNoScreenAnyoneSees() {
        if (GraphicsEnvironment.isHeadless()) return
        offScreen(true) {
            val card = OpeningCard.show("acme plants", null, listOf("Starting"), null, OpeningCard.mark(java.awt.Color(0x90, 0x85, 0xE9)))
            try {
                val bounds = card.bounds
                val screens = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration.bounds }
                // On a private display the screen is no one's; elsewhere nothing of the card is on any.
                assertTrue(OffScreen.privateDisplay || screens.none { it.intersects(bounds) }, "the card at $bounds is off every screen ($screens)")
            } finally {
                card.close()
            }
        }
    }
}
