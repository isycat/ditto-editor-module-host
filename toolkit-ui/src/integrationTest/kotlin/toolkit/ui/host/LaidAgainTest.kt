package toolkit.ui.host

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import toolkit.ui.OffScreen
import java.awt.EventQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What layout writes and a composition reads, as where a popup's anchor stands, shows in the same frame though the
 * change starts an animation; and an animation that lays something out costs one turn of composing a frame.
 */
class LaidAgainTest {
    private fun <T> onAwt(block: () -> T): T {
        val done = CompletableFuture<T>()
        EventQueue.invokeLater { runCatching(block).fold({ done.complete(it) }, { done.completeExceptionally(it) }) }
        return done.get(120, TimeUnit.SECONDS)
    }

    private fun shown(content: @Composable () -> Unit, test: () -> Unit) {
        val window = onAwt {
            SceneWindow("laid again test") { content() }.also { it.show(java.awt.Rectangle(OffScreen.spot, OffScreen.spot, 400, 300)) }
        }
        try {
            test()
        } finally {
            onAwt { window.close() }
        }
    }

    /** Runs every frame without end, as an animation does; how often it ran. */
    @Composable
    private fun ticking(tick: () -> Unit) = LaunchedEffect(Unit) { while (true) withFrameNanos { tick() } }

    @Test
    fun whatLayoutWritesShowsInItsFrameAsAnAnimationStarts() {
        var wide by mutableStateOf(false)
        val drawn = ArrayList<Pair<Int, Int>>()
        shown({
            var width by remember { mutableIntStateOf(0) }
            // Set going by the change itself, as a button's fading by the press that opens its menu.
            val fade by animateFloatAsState(if (wide) 1f else 0f)
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - fade / 2 }) {
                Box(Modifier.size(if (wide) 200.dp else 100.dp, 50.dp).onSizeChanged { width = it.width }) {
                    val composed = width
                    Box(Modifier.fillMaxSize().drawBehind { drawn += size.width.toInt() to composed })
                }
            }
        }) {
            Thread.sleep(500)
            repeat(5) {
                onAwt { wide = !wide }
                Thread.sleep(100)
            }
            val all = onAwt { drawn.toList() }
            assertTrue(all.map { it.first }.containsAll(listOf(100, 200)), "both widths drew: $all")
            assertEquals(emptyList(), all.filter { it.first != it.second }, "drawn with the width of the frame before (laid out, composed)")
        }
    }

    /** A bar that folds its label away where it finds it has no room for it. */
    @Composable
    private fun Folding(drawn: MutableList<Int>) {
        var folded by remember { mutableStateOf(false) }
        Box(Modifier.size(if (folded) 30.dp else 200.dp, 30.dp).onSizeChanged { if (it.width > 100) folded = true }) {
            Box(Modifier.fillMaxSize().drawBehind { drawn += size.width.toInt() })
        }
    }

    @Test
    fun aPartThatMeasuresItselfIsRightInItsFirstPicture() {
        val first = ArrayList<Int>()
        val later = ArrayList<Int>()
        var more by mutableStateOf(false)
        shown({
            val fade by animateFloatAsState(if (more) 1f else 0f)
            Box(Modifier.size(5.dp).graphicsLayer { alpha = fade })
            Folding(first)
            if (more) Folding(later)
        }) {
            Thread.sleep(300)
            onAwt { more = true }
            Thread.sleep(300)
            // All but what is made ready at 1 pixel, before the window has its size.
            assertEquals(listOf(30), onAwt { first.distinct() - 1 }, "in the window's first picture")
            assertEquals(listOf(30), onAwt { later.distinct() }, "as it comes")
        }
    }

    @Test
    fun anAnimationThatLaysOutTakesOneTurnAFrame() {
        var ticks = 0
        var runs = 0
        val watcher = InterfaceFrames.Watcher { runs++ }
        shown({
            var at by remember { mutableIntStateOf(0) }
            // Written by layout every frame, read as it draws only.
            var stands by remember { mutableStateOf(Offset.Zero) }
            ticking { at = (at + 1) % 100; ticks++ }
            Box(Modifier.fillMaxSize().drawBehind { drawCircle(androidx.compose.ui.graphics.Color.Red, 5f, stands) }) {
                Box(Modifier.offset { IntOffset(at, 0) }.size(20.dp).onGloballyPositioned { stands = it.positionInRoot() })
            }
        }) {
            Thread.sleep(500)
            onAwt { ticks = 0; runs = 0; InterfaceFrames.watch(watcher) }
            Thread.sleep(1_000)
            val (ran, frames) = onAwt { InterfaceFrames.unwatch(watcher); ticks to runs }
            assertTrue(frames > 5, "the animation runs: $frames frames")
            assertTrue(ran in frames - 1..frames + 1, "$ran turns in $frames frames")
        }
    }
}
