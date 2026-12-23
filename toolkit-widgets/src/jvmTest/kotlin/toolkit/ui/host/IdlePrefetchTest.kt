package toolkit.ui.host

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalPlatformPrefetchScheduler
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.cancel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import toolkit.frames.IdleBudget
import toolkit.frames.IdleTask

/** A lazy list's next row is composed in the frame scheduler's idle time, not in the frame that shows it (IDE-92b). */
@OptIn(InternalComposeUiApi::class)
class IdlePrefetchTest {
    private val waiting = ArrayDeque<IdleTask>()
    private val composed = ArrayList<Int>()
    private var open = true

    /** Called as a row is composed. */
    private var composing: (row: Int) -> Unit = {}

    /** Runs what waits, as the scheduler does after a frame. */
    private fun idle() {
        val ends = System.nanoTime() + 1_000_000_000
        val budget = IdleBudget { ends - System.nanoTime() }
        while (true) { val task = waiting.removeFirstOrNull() ?: break; while (task.run(budget)) Unit }
    }

    private val byHost: @Composable (content: @Composable () -> Unit) -> Unit = { content ->
        val prefetch = remember { IdlePrefetch({ task, urgent -> if (urgent) waiting.addFirst(task) else waiting.addLast(task) }, { open }) }
        CompositionLocalProvider(LocalPlatformPrefetchScheduler provides prefetch, content = content)
    }

    private fun scrolled(window: @Composable (content: @Composable () -> Unit) -> Unit = byHost, check: (list: LazyListState, frame: () -> Unit) -> Unit) {
        val list = LazyListState()
        val scene = ImageComposeScene(200, 200, Density(1f), Dispatchers.Unconfined) {
            window {
                LazyColumn(Modifier.height(200.dp), state = list) {
                    items(100) { row -> composing(row); composed += row; Box(Modifier.fillMaxWidth().height(20.dp)) }
                }
            }
        }
        var time = 0L
        try {
            check(list) { time += 16_666_667; scene.render(time).close() }
        } finally {
            scene.close()
        }
    }

    @Test
    fun theNextRowIsComposedBetweenFramesAndNotAgainAsItShows() = scrolled { list, frame ->
        repeat(3) { frame() }
        assertEquals((0..9).toList(), composed.distinct().sorted(), "the rows in sight")
        list.dispatchRawDelta(5f)
        frame()
        composed.clear()
        idle()
        assertEquals(listOf(11), composed, "the row after the last in sight, before it shows")
        composed.clear()
        list.dispatchRawDelta(20f)
        frame()
        assertEquals(emptyList(), composed.filter { it == 11 }, "shown as it was made")
    }

    @Test
    fun aClosedWindowsRowsAreNotMade() = scrolled { list, frame ->
        repeat(3) { frame() }
        list.dispatchRawDelta(5f)
        frame()
        composed.clear()
        assertTrue(waiting.isNotEmpty())
        open = false
        idle()
        assertEquals(emptyList(), composed)
    }

    /** A window Compose's own loop paces, its interface thread's tasks run by [passes]: none inside a frame. */
    private fun pacedByCompose(check: (list: LazyListState, frame: () -> Unit, passes: (until: () -> Boolean) -> Unit) -> Unit) {
        // A task may come from a timer's thread.
        val tasks = LinkedBlockingQueue<Runnable>()
        val ui = CoroutineScope(object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) { tasks.add(block) }
        })
        // One pass makes a row, or a later one where this machine took longer over the first than a refresh lasts: with
        // the row not made, the next pass comes from a timer.
        val passes = { until: () -> Boolean ->
            var run = 0
            while (!until()) {
                assertTrue(run++ < 100, "the row is not made in 100 passes")
                assertNotNull(tasks.poll(10, TimeUnit.SECONDS), "a pass to make the row in").run()
            }
        }
        try {
            scrolled({ content -> IdlePrefetched(ui, content) }) { list, frame -> check(list, frame, passes) }
        } finally {
            ui.cancel()
        }
    }

    @Test
    fun aWindowComposePacesMakesItsNextRowAfterTheFrameThatAsks() = pacedByCompose { list, frame, passes ->
        repeat(3) { frame() }
        composed.clear()
        list.dispatchRawDelta(5f)
        frame()
        assertEquals(listOf(10), composed.distinct(), "the frame makes the row it shows")
        composed.clear()
        passes { composed.isNotEmpty() }
        assertEquals(listOf(11), composed, "the next row after it")
    }

    /**
     * Compose makes a row only in more time than its kind took on average, and only a row made changes the average: one
     * that stalled for longer than a refresh kept every later one from being made between frames.
     */
    @Test
    fun aRowThatStalledDoesNotKeepTheNextFromBeingMade() = pacedByCompose { list, frame, passes ->
        composing = { row -> if (row == 11) Thread.sleep(200) }
        repeat(3) { frame() }
        list.dispatchRawDelta(5f)
        frame()
        passes { 11 in composed }
        // Slowly: a row the next scroll as long as the last would reach is urgent, and made whatever the average.
        repeat(4) { list.dispatchRawDelta(5f); frame() }
        assertTrue(12 !in composed)
        passes { 12 in composed }
    }
}
