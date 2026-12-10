package toolkit.ui.host

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.PlatformPrefetchRequest
import androidx.compose.ui.platform.PlatformPrefetchRequestScope
import androidx.compose.ui.platform.PlatformPrefetchScheduler
import toolkit.frames.IdleBudget
import toolkit.frames.IdleTask

/**
 * Compose's prefetch (a lazy list composing and measuring the rows it shows next) run in the frame scheduler's idle
 * time ([toolkit.frames.FrameScheduler.idle]): a window's adapter, the decisions being the scheduler's. A request of a
 * window that has closed ([open]) is dropped. Common to every platform's windows: the JVM desktop's (toolkit-ui) and
 * the native desktops' (editor-module-frame).
 */
@OptIn(InternalComposeUiApi::class)
class IdlePrefetch(
    private val idle: (task: IdleTask, urgent: Boolean) -> Unit,
    private val open: () -> Boolean,
) : PlatformPrefetchScheduler {
    override fun scheduleHighPriorityPrefetch(request: PlatformPrefetchRequest) = idle(Task(request), true)

    override fun scheduleLowPriorityPrefetch(request: PlatformPrefetchRequest) = idle(Task(request), false)

    private inner class Task(private val request: PlatformPrefetchRequest) : IdleTask, PlatformPrefetchRequestScope {
        private var budget: IdleBudget? = null

        override fun availableTimeNanos(): Long = budget?.nanosLeft() ?: 0L

        override fun run(budget: IdleBudget): Boolean {
            if (!open()) return false
            this.budget = budget
            try {
                return with(request) { execute() }
            } finally {
                this.budget = null
            }
        }
    }
}
