package toolkit.ui

import java.awt.EventQueue
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The opening card goes on drawing while AWT's event thread is busy, as it is for seconds while the one-window host
 * composes and opens an app's first window: its bar moves on by time, and a step said meanwhile shows. Off every screen.
 */
class OpeningCardWhileBusyTest {
    @Test
    fun theCardDrawsWhileTheInterfaceThreadIsBusy() {
        // The card's own window: Windows' layered window, or an X11 window of its own on Linux.
        val os = System.getProperty("os.name")
        if (!os.startsWith("Windows") && !(os.startsWith("Linux") && !System.getenv("DISPLAY").isNullOrEmpty())) return
        // A last start that took 2 s in its first step: the bar moves on by time, a pixel every few milliseconds.
        val timings = Files.createTempFile("opening", ".timings")
        Files.writeString(timings, "Starting\t2000\nOpening\t1000\n")
        // The card keeps this start's timings there as it closes, on a thread of its own.
        timings.toFile().deleteOnExit()
        val card = OpeningCard.show("acme plants", null, listOf("Starting", "Opening"), timings, OpeningCard.mark(java.awt.Color(0x90, 0x85, 0xE9)))
        val busy = CountDownLatch(1)
        val free = CountDownLatch(1)
        try {
            EventQueue.invokeLater {
                busy.countDown()
                free.await(BUSY_SECONDS, TimeUnit.SECONDS)
            }
            check(busy.await(BUSY_SECONDS, TimeUnit.SECONDS)) { "the event thread never took the work" }
            val before = card.presented
            Thread.sleep(1_000)
            val byTime = card.presented - before
            card.step("Opening", 0.5)
            Thread.sleep(200)
            val afterStep = card.presented - before - byTime
            free.countDown()
            // 30 pictures a second while the bar moves: 1 s of it, with room for a slow machine.
            assertTrue(byTime >= 20, "the card drew $byTime pictures in 1 s with the event thread busy")
            assertTrue(afterStep >= 1, "a step said while the event thread was busy never showed")
        } finally {
            free.countDown()
            card.close()
        }
    }

    private companion object {
        const val BUSY_SECONDS = 30L
    }
}
