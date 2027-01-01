package toolkit.ui.host

/**
 * A call that waits for the system and may never return ([wait], Windows' DwmFlush), made on a thread of its own,
 * [name]d, so whoever needs what it waits for stands still for [longestNanos] at most. Used from one thread at a time.
 */
internal class BoundedWait(name: String, private val longestNanos: Long, private val wait: () -> Boolean) {
    private val lock = Object()

    /** Whether a call is asked for and has not returned. Under [lock]. */
    private var out = false

    /** What the last call returned. Under [lock]. */
    private var came = false

    init {
        Thread(::calls, name).apply {
            isDaemon = true
            start()
        }
    }

    /**
     * Calls [wait]; what it returned, or false where it did not return in time. While that call is still out, false at once
     * and no other is made: the caller goes by time until it returns.
     */
    fun next(): Boolean = synchronized(lock) {
        if (out) return false
        out = true
        lock.notifyAll()
        val end = System.nanoTime() + longestNanos
        while (out) {
            val left = end - System.nanoTime()
            if (left <= 0) return false
            lock.wait(left / 1_000_000, (left % 1_000_000).toInt())
        }
        came
    }

    private fun calls() {
        while (true) {
            synchronized(lock) { while (!out) lock.wait() }
            val returned = runCatching(wait).getOrDefault(false)
            synchronized(lock) {
                came = returned
                out = false
                lock.notifyAll()
            }
        }
    }
}
