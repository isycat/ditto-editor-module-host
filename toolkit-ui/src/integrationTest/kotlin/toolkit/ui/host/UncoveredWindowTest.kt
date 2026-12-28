package toolkit.ui.host

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import org.junit.Assume
import toolkit.ui.OffScreen
import toolkit.ui.OpeningCard
import java.awt.EventQueue
import java.awt.Rectangle
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * X11 without a compositor keeps nothing of a window that another covers: what stood under it is asked of the window
 * again once it is uncovered. A window that opens behind the opening card shows its interface as the card goes, though
 * nothing in the interface changed.
 */
class UncoveredWindowTest {
    private fun <T> onAwt(block: () -> T): T {
        val done = java.util.concurrent.CompletableFuture<T>()
        EventQueue.invokeLater { runCatching(block).fold({ done.complete(it) }, { done.completeExceptionally(it) }) }
        return done.get(60, TimeUnit.SECONDS)
    }

    @Test
    fun aWindowUncoveredShowsItsInterfaceWithNothingChangedInIt() {
        Assume.assumeTrue("a private X11 display", System.getProperty("os.name").orEmpty().startsWith("Linux") && OffScreen.privateDisplay)
        val robot = java.awt.Robot()
        // The card stands in the middle of the screen as it does for a person: the display is no one's.
        val before = System.getProperty(OffScreen.PROPERTY)
        System.clearProperty(OffScreen.PROPERTY)
        try {
            val card = OpeningCard.show("uncovered", null, listOf("Opening"), null, OpeningCard.Look(java.awt.Color.BLUE, java.awt.Color.BLUE))
            val at = card.bounds
            val scene = onAwt {
                SceneWindow("uncovered", java.awt.datatransfer.Clipboard("uncovered test")) {
                    Box(Modifier.fillMaxSize().background(Color.Red))
                }.also { it.show(Rectangle(at.x - AROUND, at.y - AROUND, at.width + 2 * AROUND, at.height + 2 * AROUND)) }
            }
            try {
                // A window manager keeps the card over it. With none, as on a build's machines, X11 opens it over the card.
                onAwt { scene.window.toBack() }
                // Its first frames are over: nothing asks for another.
                Thread.sleep(SETTLED_MS)
                val beside = robot.getPixelColor(at.x - AROUND / 2, at.y + at.height / 2)
                assertNotEquals(java.awt.Color.RED, robot.getPixelColor(at.x + at.width / 2, at.y + at.height / 2), "the card covers the window")
                assertEquals(java.awt.Color.RED, beside, "the window beside the card")
                val drawn = onAwt { scene.frames }
                card.close()
                val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                fun under() = robot.getPixelColor(at.x + at.width / 2, at.y + at.height / 2)
                while (under() != java.awt.Color.RED && System.nanoTime() < until) Thread.sleep(20)
                assertEquals(java.awt.Color.RED, under(), "what the card covered, after ${onAwt { scene.frames } - drawn} frames more")
                // Drawn again, it rests.
                Thread.sleep(SETTLED_MS)
                val again = onAwt { scene.frames }
                Thread.sleep(SETTLED_MS)
                assertEquals(again, onAwt { scene.frames }, "frames drawn at rest")
            } finally {
                card.close()
                onAwt { scene.close() }
            }
        } finally {
            before?.let { System.setProperty(OffScreen.PROPERTY, it) }
        }
    }

    private companion object {
        const val SETTLED_MS = 1_000L

        /** How far the window reaches past the card on each side. */
        const val AROUND = 100
    }
}
