package toolkit.ui.host

import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The interface's thread runs above normal in Windows' scheduling (on macOS, at user-interactive service; on Linux, at a
 * nice level below 0 that RealtimeKit set), and what it starts runs at normal, in Java's priority and in the system's,
 * as the pools it starts work for (coroutines', the fork-join pool's) must.
 */
class UiThreadPriorityTest {
    private val system = System.getProperty("os.name").orEmpty()

    @Test
    fun raisesTheInterfaceAndNothingItStarts() {
        val seen = CompletableFuture<List<Int?>>()
        Thread {
            UiThreadPriority.keep()
            UiThreadPriority.keep()
            // On Linux RealtimeKit is asked on a thread of its own; it answers within moments.
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (system == "Linux" && rtkit && UiThreadPriority.ofThisThread() == 0 && System.nanoTime() < deadline) Thread.onSpinWait()
            val raised = UiThreadPriority.ofThisThread()
            val started = CompletableFuture<List<Int?>>()
            Thread { started.complete(listOf(Thread.currentThread().priority, UiThreadPriority.ofThisThread())) }.apply {
                start()
                join()
            }
            seen.complete(listOf(raised) + started.get())
        }.apply {
            start()
            join()
        }
        val (raised, startedJava, startedSystem) = seen.get(10, TimeUnit.SECONDS)
        assertEquals(Thread.NORM_PRIORITY, startedJava)
        if (!system.startsWith("Windows") && !system.startsWith("Mac") && !(system == "Linux" && rtkit)) return
        assertEquals(UiThreadPriority.ABOVE_NORMAL, raised)
        assertEquals(0, startedSystem)
    }

    @Test
    fun onLinuxTheNiceLevelIsTheOneAsked() {
        if (system != "Linux" || !rtkit) return
        val nice = CompletableFuture<Int>()
        Thread {
            RealtimeKit.raise(RealtimeKit.thisThread(), UiThreadPriority.LINUX_NICE)
            nice.complete(RealtimeKit.niceOfThisThread())
        }.apply {
            start()
            join()
        }
        assertEquals(UiThreadPriority.LINUX_NICE, nice.get(10, TimeUnit.SECONDS))
    }

    /** Whether RealtimeKit answers on this machine's system bus (a desktop's does; a build machine's may have none). */
    private val rtkit: Boolean by lazy {
        val answered = CompletableFuture<Boolean>()
        Thread { answered.complete(runCatching { RealtimeKit.raise(RealtimeKit.thisThread(), 0) }.isSuccess) }.apply {
            isDaemon = true
            start()
        }
        runCatching { answered.get(5, TimeUnit.SECONDS) }.getOrDefault(false)
    }
}
