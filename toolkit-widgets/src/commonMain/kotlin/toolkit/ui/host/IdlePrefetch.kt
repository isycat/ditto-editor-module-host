package toolkit.ui.host

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.LocalPlatformPrefetchScheduler
import androidx.compose.ui.platform.PlatformPrefetchRequest
import androidx.compose.ui.platform.PlatformPrefetchRequestScope
import androidx.compose.ui.platform.PlatformPrefetchScheduler
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import toolkit.frames.FrameEnd
import toolkit.frames.FrameScheduler
import toolkit.frames.IdleBudget
import toolkit.frames.IdleTask
import toolkit.frames.TimedRefreshes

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

/**
 * [content] with its lazy lists' prefetch in the time between frames, for a window whose frames Compose's own loop paces
 * (macOS's native window, the browser's page) and which gives them none. No frame runs through the scheduler here: work
 * asked for in a frame runs after it, a refresh's worth a refresh, as [FrameScheduler.idle] runs it at rest. [ui]
 * dispatches to the interface thread as a task of its own, never inside a frame, as a composition's own scope does.
 */
@OptIn(InternalComposeUiApi::class)
@Composable
fun IdlePrefetched(ui: CoroutineScope, content: @Composable () -> Unit) {
    val prefetch = remember(ui) {
        val clock = TimeSource.Monotonic.markNow()
        val nanoTime = { clock.elapsedNow().inWholeNanoseconds }
        val scheduler = FrameScheduler(ui, TimedRefreshes(ui, nanoTime), nanoTime) { FrameEnd(drew = false, again = false) }
        IdlePrefetch(scheduler::idle) { ui.isActive }
    }
    CompositionLocalProvider(LocalPlatformPrefetchScheduler provides prefetch, content = content)
}
