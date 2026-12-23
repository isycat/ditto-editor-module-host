package toolkit.frames

/**
 * Work done between frames, in the time a frame leaves before the next: a lazy list composing and measuring the rows
 * it will show next (Compose's prefetch). Asked and run on the interface thread ([FrameScheduler.idle]).
 */
fun interface IdleTask {
    /**
     * Does what fits in [budget]'s time. Returns true when there is more to do: the task runs again in the next idle
     * time, before the tasks behind it. One that returns with time left found it too short: with no frame wanted, it is
     * offered more the next time ([FrameScheduler.idle]).
     */
    fun run(budget: IdleBudget): Boolean
}

/** How much time an [IdleTask] has. */
fun interface IdleBudget {
    /** Nanoseconds left before the next frame may need the interface thread; zero or less when none. */
    fun nanosLeft(): Long
}

/** The tasks waiting for idle time: urgent ones first, each kind in the order asked. */
internal class IdleQueue {
    private val urgent = ArrayDeque<IdleTask>()
    private val later = ArrayDeque<IdleTask>()

    val waiting: Boolean get() = urgent.isNotEmpty() || later.isNotEmpty()

    fun add(task: IdleTask, urgent: Boolean) {
        if (urgent) this.urgent.addLast(task) else later.addLast(task)
    }

    /**
     * Runs tasks while [budget] has time, the first again where it has more to do; it stops at a task that ran out of
     * time. The first task alone is offered [extraNanos] more. Returns whether the task it stopped at gave back time it
     * was offered. A task that throws is dropped, then the failure goes on.
     */
    fun run(budget: IdleBudget, extraNanos: Long = 0L): Boolean {
        var offered = if (extraNanos == 0L) budget else IdleBudget { budget.nanosLeft() + extraNanos }
        while (budget.nanosLeft() > 0) {
            val queue = if (urgent.isNotEmpty()) urgent else if (later.isNotEmpty()) later else return false
            val more = try {
                queue.first().run(offered)
            } catch (failure: Throwable) {
                queue.removeFirst()
                throw failure
            }
            if (more) return offered.nanosLeft() > 0
            queue.removeFirst()
            offered = budget
        }
        return false
    }

    fun clear() {
        urgent.clear()
        later.clear()
    }
}
