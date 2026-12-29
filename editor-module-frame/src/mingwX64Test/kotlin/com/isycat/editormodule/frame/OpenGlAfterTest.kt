package com.isycat.editormodule.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowGraphics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The program's own work holds back a window's first OpenGL frame ([runWindow]'s openGlAfter), and the CPU draws until then. */
class OpenGlAfterTest {
    private val beside = CoroutineScope(Dispatchers.Default)

    @Test
    fun openGlDrawsOnceTheWorkHasEnded() = opens(beside.launch { delay(500) })

    @Test
    fun workThatIsCancelledHasEndedToo() {
        val work = Job()
        beside.launch {
            delay(500)
            work.cancelAndJoin()
        }
        opens(work)
    }

    /** Nothing but the end of the work asks for the frame that OpenGL draws. */
    @Test
    fun aWindowAtRestDrawsAgainAsTheWorkEnds() = opens(beside.launch { delay(500) }, moving = false)

    private fun opens(work: Job, moving: Boolean = true) {
        if (!mayOpenWindows()) return println("skipped: somebody may sit at this screen")
        var byCpu = 0
        var byOpenGl = 0
        var tooSoon = 0
        // As each frame ends, not as the content draws: a frame OpenGL draws of what did not change replays it.
        fun count() {
            WindowGraphics.afterFrame {
                if (WindowGraphics.context == null) byCpu++ else {
                    byOpenGl++
                    if (!work.isCompleted) tooSoon++
                }
                count()
            }
        }
        count()
        // Else the processor draws every frame where it plays the graphics card, as on a machine without one.
        WindowGraphics.need()
        runWindow("Waits", DpSize(320.dp, 240.dp), icon = null, openGlAfter = work) { window ->
            var frame by remember { mutableIntStateOf(0) }
            // Read as it draws, so that each frame does.
            Box(Modifier.fillMaxSize().drawBehind { check(frame >= 0) })
            LaunchedEffect(Unit) {
                withTimeoutOrNull(30_000) {
                    while (byOpenGl == 0) if (moving) withFrameNanos { frame++ } else delay(20)
                }
                endWindow(window.quit)
            }
        }
        println("frames drawn by the CPU: $byCpu, by OpenGL: $byOpenGl")
        assertEquals(0, tooSoon, "frames OpenGL drew before the work had ended")
        assertTrue(byCpu > 0, "no frame showed before the work had ended")
        assertTrue(byOpenGl > 0, "OpenGL drew no frame in 30 s")
    }
}
