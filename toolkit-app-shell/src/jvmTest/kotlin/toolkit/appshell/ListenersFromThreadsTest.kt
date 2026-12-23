package toolkit.appshell

import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals

/** Those who listen to a setting come and go on any thread, as a closed project's documents do (EDITOR-47). */
class ListenersFromThreadsTest {
    @Test
    fun noneIsLostOrLeftAsThreadsAddAndRemoveThemAtOnce() {
        val settings = InterfaceSettings(null)
        val heard = AtomicInteger()
        val gone = AtomicInteger()
        val start = CountDownLatch(1)
        val failures = java.util.concurrent.ConcurrentLinkedQueue<Throwable>()
        val threads = List(8) {
            thread {
                start.await()
                runCatching {
                    repeat(500) {
                        settings.onKeepUnsavedWorkChanged { gone.incrementAndGet() }()
                        settings.onKeepUnsavedWorkChanged { heard.incrementAndGet() }
                    }
                }.onFailure(failures::add)
            }
        }
        start.countDown()
        repeat(200) { settings.chooseKeepUnsavedWork(it % 2 == 1) }
        threads.forEach(Thread::join)
        assertEquals(emptyList(), failures.toList())
        heard.set(0)
        gone.set(0)
        settings.chooseKeepUnsavedWork(!settings.keepUnsavedWork)
        assertEquals(4000, heard.get(), "each that listens hears once")
        assertEquals(0, gone.get(), "none that stopped hears")
    }

    @Test
    fun oneListenerAddedTwiceStopsOnceForEach() {
        val settings = InterfaceSettings(null)
        var heard = 0
        val listener = { _: Boolean -> heard++; Unit }
        val stop = settings.onKeepUnsavedWorkChanged(listener)
        settings.onKeepUnsavedWorkChanged(listener)
        stop()
        stop()
        settings.chooseKeepUnsavedWork(false)
        assertEquals(1, heard)
    }
}
