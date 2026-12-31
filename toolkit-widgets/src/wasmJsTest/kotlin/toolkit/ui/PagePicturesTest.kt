@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package toolkit.ui

import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.browser.window
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.promise
import org.w3c.dom.HTMLCanvasElement
import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** The feedback card's picture of the page, and its key there. */
class PagePicturesTest {
    /** The browser's own frames, as an interface in the page has them. */
    private object Frames : MonotonicFrameClock {
        override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R =
            suspendCoroutine { done -> window.requestAnimationFrame { at -> done.resume(onFrame((at * 1e6).toLong())) } }
    }

    @Test
    fun aCanvasOfTheGraphicsCardIsDrawnOnceMoreAndStandsWhereItsZIndexPutsIt() = CoroutineScope(Dispatchers.Default + Frames).promise {
        val drawn = canvas(webgl = true, color = "255,0,0", z = 100, left = 0)
        val below = canvas(webgl = false, color = "0,0,255", z = 50, left = 20)
        val gone = canvas(webgl = true, color = "0,255,0", z = 100, left = 100)
        val end = PagePictures.canvas({ drawn }) { done -> redraw(drawn); done() }
        PagePictures.canvas({ gone }) { done -> redraw(gone); done() }()
        val none = PagePictures.canvas({ null }) { error("there is no canvas to draw in") }
        try {
            // Shown by now, so what the graphics card drew is gone from its canvas.
            repeat(3) { Frames.withFrameNanos {} }
            val picture = PagePictures.capture()
            val scale = window.devicePixelRatio
            fun at(x: Int, y: Int) = picture.getColor((x * scale).toInt(), (y * scale).toInt())
            assertEquals((window.innerWidth * scale).toInt(), picture.width)
            assertEquals(0xFFFF0000.toInt(), at(10, 10))
            assertEquals(0xFFFF0000.toInt(), at(30, 10), "over the canvas below it")
            assertEquals(0xFF0000FF.toInt(), at(50, 10))
            assertNotEquals(0xFF00FF00.toInt(), at(110, 10), "one no longer told of")
            picture.close()
        } finally {
            end()
            none()
            for (canvas in listOf(drawn, below, gone)) canvas.remove()
        }
        null
    }

    @Test
    fun theBrowserKeepsF12() = assertEquals(KeyChord(KeyCodes.F8), feedbackKey)
}

private fun canvas(webgl: Boolean, color: String, z: Int, left: Int): HTMLCanvasElement = js(
    """{
        const it = document.createElement('canvas');
        it.width = 40;
        it.height = 40;
        it.style.cssText = 'position: fixed; top: 0; width: 40px; height: 40px; left: ' + left + 'px; z-index: ' + z;
        document.body.appendChild(it);
        const [r, g, b] = color.split(',').map(Number);
        if (webgl) {
            const gl = it.getContext('webgl');
            it.redraw = () => { gl.clearColor(r / 255, g / 255, b / 255, 1); gl.clear(gl.COLOR_BUFFER_BIT); };
        } else {
            const pen = it.getContext('2d');
            it.redraw = () => { pen.fillStyle = 'rgb(' + color + ')'; pen.fillRect(0, 0, 40, 40); };
        }
        it.redraw();
        return it;
    }""",
)

private fun redraw(canvas: HTMLCanvasElement): Unit = js("canvas.redraw()")
