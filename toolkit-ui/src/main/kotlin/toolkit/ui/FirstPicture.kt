package toolkit.ui

import java.util.concurrent.CountDownLatch

/**
 * Holds start work a program's first picture does not need until its first window has drawn, so the work does not
 * take the cores the window is made and drawn on. A program that [hold]s calls [drawn] once that window's first frame
 * is drawn; work off the interface's thread calls [await] before it starts, which waits only where a program holds.
 */
object FirstPicture {
    private val shown = CountDownLatch(1)

    @Volatile
    private var held = false

    /** Holds what [await]s until [drawn], from the program's start. */
    fun hold() {
        held = true
    }

    /** The first window's first frame is drawn: what waits goes ahead. */
    fun drawn() {
        shown.countDown()
    }

    /** Returns once the first picture is drawn, or at once where the program holds nothing. Never on the interface's thread. */
    fun await() {
        if (held) shown.await()
    }
}
