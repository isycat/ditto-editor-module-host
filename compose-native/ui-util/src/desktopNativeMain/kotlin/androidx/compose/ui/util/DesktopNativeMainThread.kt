package androidx.compose.ui.util

import kotlin.coroutines.CoroutineContext
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable

/**
 * The main thread of a native desktop program, where its window's events and Compose's work run: what
 * Dispatchers.Main is where kotlinx.coroutines has one (macOS), which it has not on Linux or Windows. Work dispatched
 * from any thread waits in [dispatcher]'s queue until the program's event loop, on the main thread, [runs] it; the loop
 * is told of new work by [wake], so it can stop waiting for events.
 */
object DesktopNativeMainThread {
    private val lock = SynchronizedObject()
    private var queue = ArrayList<Runnable>()
    private var running = ArrayList<Runnable>()

    /** Called after work is queued, on the thread that queued it: the event loop's way to stop waiting. */
    var wake: () -> Unit = {}

    val dispatcher: CoroutineDispatcher = object : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            synchronized(lock) { queue.add(block) }
            wake()
        }

        override fun toString() = "DesktopNativeMainThread"
    }

    /** Whether work is waiting. */
    val hasWork: Boolean get() = synchronized(lock) { queue.isNotEmpty() }

    /** Runs the work queued so far, on the calling thread, which is the main thread; work it queues waits for the next call. */
    fun runs() {
        val work = synchronized(lock) {
            val ready = queue
            queue = running
            running = ready
            ready
        }
        try {
            for (block in work) block.run()
        } finally {
            work.clear()
        }
    }
}
