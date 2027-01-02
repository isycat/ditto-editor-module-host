@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package toolkit.ui

import androidx.compose.runtime.withFrameNanos
import kotlinx.browser.document
import kotlinx.coroutines.CompletableDeferred
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import org.khronos.webgl.Int8Array
import org.w3c.dom.HTMLCanvasElement
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

/**
 * Pictures of the page as it shows, as the feedback card has them: the interface's canvas and every other canvas in the
 * page, one over another as they stand. A browser empties a canvas drawn by the graphics card (WebGPU, WebGL) once its
 * frame is shown, so one a program draws itself, as a 3D view, is told of here ([canvas]), or its place stays empty.
 */
object PagePictures {
    private class Drawn(val canvas: () -> HTMLCanvasElement?, val draw: (drawn: () -> Unit) -> Unit)

    private val canvases = mutableListOf<Drawn>()

    /**
     * Has pictures of the page show the canvas [canvas] names, which the graphics card draws. It is asked each time, as a
     * program may make another after it lost the graphics card, and names none while there is none. [draw] draws in it once more what it shows
     * and calls `drawn` right after, before it gives the browser back its turn (in the same call, or in the frame the
     * drawing is next made in, not in a coroutine resumed later). The returned call ends it, as the canvas goes.
     */
    fun canvas(canvas: () -> HTMLCanvasElement?, draw: (drawn: () -> Unit) -> Unit): () -> Unit {
        val drawn = Drawn(canvas, draw)
        canvases += drawn
        return { canvases -= drawn }
    }

    private val others = mutableListOf<(page: JsAny, done: () -> Unit) -> Unit>()

    /**
     * Has pictures of the page show what another program draws in it, which has its own Compose and tells of its canvases
     * there: [keep] has that keep them in `page` ([keepIn]), and calls `done` after. The returned call ends it.
     */
    fun join(keep: (page: JsAny, done: () -> Unit) -> Unit): () -> Unit {
        others += keep
        return { others -= keep }
    }

    /** Keeps in [page], a picture another program in the page is taking ([join]), what this one's canvases, all in [element], hold. */
    suspend fun keepIn(page: JsAny, element: org.w3c.dom.Element) = keepOwn(page, element)

    /** The page as it next shows, in the screen's own pixels, immutable. */
    suspend fun capture(): Bitmap {
        val page = newPicture()
        for (other in others.toList()) suspendCoroutine { done -> once(REDRAW_MILLIS, { done.resume(Unit) }) { end -> other(page, end) } }
        keepOwn(page, document.documentElement!!)
        val width = pictureWidth(page)
        val height = pictureHeight(page)
        val pixels = WebBytes.toKotlin(composed(page))
        return Bitmap().apply {
            check(installPixels(ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL), pixels, width * 4)) { "the page is too large for a picture" }
            setImmutable()
        }
    }

    private suspend fun keepOwn(page: JsAny, within: org.w3c.dom.Element) {
        // What is changing as this is asked, as a menu that goes, is drawn first.
        withFrameNanos {}
        for (drawn in canvases.toList()) {
            if (drawn.canvas()?.isConnected != true) continue
            suspendCoroutine { done ->
                once(REDRAW_MILLIS, { done.resume(Unit) }) { end ->
                    drawn.draw {
                        drawn.canvas()?.let { keep(page, it) }
                        end()
                    }
                }
            }
        }
        // The interface draws in the frame it is told of here, and its canvas holds that until the browser has its turn.
        val kept = CompletableDeferred<Unit>()
        withFrameNanos { afterFrame { keepRest(page, within); kept.complete(Unit) } }
        kept.await()
    }

    /** How long a canvas may take to draw again before the picture goes on without it. */
    private const val REDRAW_MILLIS = 1500
}

/** Calls [work] with what ends it, and [ended] once, as that is called or after [millis]. */
private fun once(millis: Int, ended: () -> Unit, work: (end: () -> Unit) -> Unit): Unit = js(
    """{
        let over = false;
        const end = () => { if (!over) { over = true; clearTimeout(late); ended(); } };
        const late = setTimeout(end, millis);
        try { work(end); } catch (failure) { end(); }
    }""",
)

/** A picture being put together: what each canvas held, by the canvas. */
private fun newPicture(): JsAny = js("({ held: new Map(), scale: window.devicePixelRatio || 1 })")

/** Keeps in [page] what [canvas] holds now. */
private fun keep(page: JsAny, canvas: JsAny): Unit = js(
    """{
        if (!canvas.width || !canvas.height) return;
        const copy = document.createElement('canvas');
        copy.width = canvas.width;
        copy.height = canvas.height;
        copy.getContext('2d').drawImage(canvas, 0, 0);
        page.held.set(canvas, copy);
    }""",
)

/** Runs [task] once what the browser runs now has ended, before it shows anything. */
private fun afterFrame(task: () -> Unit): Unit = js("queueMicrotask(task)")

/** Keeps in [page] what the canvases hold that no program told of, those in the page's components too: the interface's own is in one. */
private fun keepRest(page: JsAny, within: org.w3c.dom.Element): Unit = js(
    """{
        const all = (root) => Array.from(root.querySelectorAll('*')).flatMap((it) => (it.tagName === 'CANVAS' ? [it] : []).concat(it.shadowRoot ? all(it.shadowRoot) : []));
        for (const canvas of all(within)) {
            if (page.held.has(canvas) || !canvas.width || !canvas.height) continue;
            const copy = document.createElement('canvas');
            copy.width = canvas.width;
            copy.height = canvas.height;
            copy.getContext('2d').drawImage(canvas, 0, 0);
            page.held.set(canvas, copy);
        }
    }""",
)

/**
 * The bytes (blue, green, red and opaque) of what [page] kept, each canvas where it stands: those of a lower z-index
 * below, by the outermost of the elements round a canvas that has one, and else in the page's order.
 */
private fun composed(page: JsAny): Int8Array = js(
    """{
        const picture = document.createElement('canvas');
        picture.width = Math.max(1, Math.round(window.innerWidth * page.scale));
        picture.height = Math.max(1, Math.round(window.innerHeight * page.scale));
        const pen = picture.getContext('2d', { willReadFrequently: true });
        pen.fillStyle = 'white';
        pen.fillRect(0, 0, picture.width, picture.height);
        for (const ground of [document.documentElement, document.body]) {
            pen.fillStyle = getComputedStyle(ground).backgroundColor;
            pen.fillRect(0, 0, picture.width, picture.height);
        }
        // The order of each element round it that has one, the outermost first: what is in one never stands over what is over that.
        const depth = (canvas) => {
            const order = [];
            for (let at = canvas; at; at = at.parentElement || (at.getRootNode().host || null)) {
                const own = parseInt(getComputedStyle(at).zIndex);
                if (!isNaN(own)) order.unshift(own);
            }
            return order;
        };
        const all = (root) => Array.from(root.querySelectorAll('*')).flatMap((it) => (it.tagName === 'CANVAS' ? [it] : []).concat(it.shadowRoot ? all(it.shadowRoot) : []));
        const shown = all(document).filter((it) => page.held.has(it) && getComputedStyle(it).visibility !== 'hidden').map((it) => [depth(it), it]);
        const above = (a, b) => { for (let i = 0; i < Math.max(a.length, b.length); i++) if ((a[i] || 0) !== (b[i] || 0)) return (a[i] || 0) - (b[i] || 0); return 0; };
        shown.sort((a, b) => above(a[0], b[0]));
        for (const [z, canvas] of shown) {
            const at = canvas.getBoundingClientRect();
            if (at.width && at.height) pen.drawImage(page.held.get(canvas), at.left * page.scale, at.top * page.scale, at.width * page.scale, at.height * page.scale);
        }
        const pixels = pen.getImageData(0, 0, picture.width, picture.height).data;
        for (let i = 0; i < pixels.length; i += 4) {
            const red = pixels[i];
            pixels[i] = pixels[i + 2];
            pixels[i + 2] = red;
        }
        return new Int8Array(pixels.buffer);
    }""",
)

private fun pictureWidth(page: JsAny): Int = js("Math.max(1, Math.round(window.innerWidth * page.scale))")
private fun pictureHeight(page: JsAny): Int = js("Math.max(1, Math.round(window.innerHeight * page.scale))")
