@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package toolkit.ui.host

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.util.DesktopNativeMainThread
import androidx.compose.ui.window.WindowGraphics
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.withFrameNanos
import org.jetbrains.skia.BackendTexture
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.SurfaceOrigin
import toolkit.pictures.PictureHandles
import toolkit.pictures.SharedPictures
import kotlin.coroutines.EmptyCoroutineContext

/**
 * Shows the pictures another graphics API draws on the interface's device ([SharedPictures]), a view's Vulkan frames,
 * in the native window's own OpenGL drawing: each picture pixel for pixel, at the size the view is laid out at, which the
 * pictures are drawn at from then on; the newest finished as each frame draws, under whatever the interface draws above
 * it. As the JVM's SharedView, through the window's drawing as compose-native gives it ([WindowGraphics]).
 */
@Composable
fun SharedView(pictures: SharedPictures, modifier: Modifier = Modifier) {
    Box(modifier.then(SharedPicturesElement(pictures)))
}

/**
 * Has the interface draw again, from any thread: a source shown in a [SharedView] has finished a picture, which the
 * interface's next frame takes.
 */
fun showNewerPictures() = DesktopNativeMainThread.dispatcher.dispatch(EmptyCoroutineContext, Runnable { SharedPicturesNode.newer() })

/** The graphics card the interface draws on, as other graphics APIs name it, to share pictures with it ([SharedView]). */
object InterfaceDevice {
    private val device = CompletableDeferred<SharedPictures.Device?>()
    private var asked = false

    /**
     * The device the interface's OpenGL context draws on, once a window, shown or not, has drawn with it;
     * null where the context cannot import pictures by the platform's handles: GL_EXT_memory_object_fd and
     * GL_EXT_semaphore_fd on Linux, GL_EXT_memory_object_win32 and GL_EXT_semaphore_win32 on Windows. Null also where
     * the system has no OpenGL at all, and the processor draws the windows.
     */
    val sharing: Deferred<SharedPictures.Device?>
        get() {
            DesktopNativeMainThread.dispatcher.dispatch(EmptyCoroutineContext, Runnable { ask() })
            return device
        }

    /** On the main thread: has the device read, once. */
    private fun ask() {
        if (asked) return
        asked = true
        // Also a card the processor plays may share pictures: the windows are to draw through it then.
        WindowGraphics.need()
        readAfterNextFrame()
    }

    /**
     * On the main thread: reads the device as the next frame OpenGL draws ends, its context current. A frame the CPU
     * draws, before the window's OpenGL is ready (Windows), knows no device: asked again after the next, of any window,
     * so out of this frame, whose window's own next one may never come.
     */
    private fun readAfterNextFrame() {
        WindowGraphics.afterFrame {
            if (WindowGraphics.context != null) device.complete(SharingGl.find()?.device())
            else if (!WindowGraphics.comes) device.complete(null)
            else DesktopNativeMainThread.dispatcher.dispatch(EmptyCoroutineContext, Runnable { readAfterNextFrame() })
        }
    }
}

private data class SharedPicturesElement(val pictures: SharedPictures) : ModifierNodeElement<SharedPicturesNode>() {
    override fun create() = SharedPicturesNode(pictures)
    override fun update(node: SharedPicturesNode) = node.show(pictures)
}

/** The pictures of one source the window's OpenGL context has imported, and the one it shows. On the main thread. */
private class SharedPicturesNode(private var source: SharedPictures) : Modifier.Node(), DrawModifierNode, LayoutAwareModifierNode {
    private class Imported(val memory: UInt, val texture: UInt, val ready: UInt, val done: UInt, val image: Image)

    private val imported = HashMap<SharedPictures.Picture, Imported>()
    private var shown: SharedPictures.Picture? = null

    /** The count of pictures the source had finished when this last took one. */
    private var taken = -1L

    /** A picture taken that OpenGL did not import, tried again as each frame draws until it does or the source draws at another size. */
    private var missed: SharedPictures.Picture? = null

    /** How often an import failed in a row. */
    private var tries = 0

    /** The OpenGL functions of the window's context, looked up as it first draws a picture. */
    private var gl: SharingGl? = null

    /** The window's context, which the pictures are imported into, and let go of in. */
    private var window: WindowGl? = null

    fun show(pictures: SharedPictures) {
        if (pictures === source) return
        letGo()
        source = pictures
        taken = -1L
        invalidateDraw()
    }

    override fun onAttach() {
        attached += this
        WindowGraphics.need()
        // As each frame starts, its composition run: draws again where the source has finished a picture since, as the
        // JVM's views are told at every frame (InterfaceFrames.watch).
        coroutineScope.launch {
            while (true) withFrameNanos { if (source.finished != taken || missed != null && tries < TRIES) invalidateDraw() }
        }
    }

    override fun onDetach() {
        attached -= this
        letGo()
    }

    override fun onRemeasured(size: IntSize) = source.resize(size.width, size.height)

    override fun ContentDrawScope.draw() {
        drawContent()
        val image = newest() ?: return
        // Drawn as it is, unscaled: a picture of the size before a resize stands at its corner until the next comes.
        drawContext.canvas.nativeCanvas.drawImage(image, 0f, 0f)
    }

    /** The newest picture, taken and waited for as the frame draws; the one before handed back as the frame ends. */
    private fun newest(): Image? {
        val skia = WindowGraphics.context ?: return null
        val gl = gl ?: SharingGl.find()?.also { gl = it } ?: return null
        if (window == null) window = WindowGl.drawing()
        val newer = missed?.takeUnless { it.retired } ?: takeNewer()
        val made = newer?.let { imported[it] ?: import(gl, skia, it)?.also { made -> imported[it] = made } }
        if (newer != null && made == null) {
            // Neither shown nor handed back: the producer would wait for good on a semaphore this never signals.
            missed = newer
            if (++tries == TRIES) platform.posix.fputs("a view's picture of ${newer.width} by ${newer.height} was not imported by OpenGL\n", platform.posix.stderr)
        } else if (newer != null && made != null) {
            missed = null
            tries = 0
            // The GPU reads it once the producer's drawing into it has ended.
            gl.waitSemaphore(made.ready, made.texture)
            val before = shown
            if (before != null) {
                val from = source
                WindowGraphics.afterFrame { handBack(gl, from, before) }
            }
            shown = newer
            // Pictures of a size the source has drawn its last of, never to come again: the one handed back goes as it is.
            for (stale in imported.keys.filter { it.retired && it !== newer && it !== before }) forget(gl, stale)
        }
        return shown?.let { imported[it]?.image }
    }

    /** What the source finished since, any it never draws at again given up first. */
    private fun takeNewer(): SharedPictures.Picture? {
        missed?.let(source::refuse)
        missed = null
        taken = source.finished
        return source.takeNewer()
    }

    /** Hands [picture] back to [from] once the frame's work reading it is submitted; forgets it where it never comes again. */
    private fun handBack(gl: SharingGl, from: SharedPictures, picture: SharedPictures.Picture) {
        val made = imported[picture] ?: return
        gl.signalSemaphore(made.done, made.texture)
        // Submitted before the producer waits on it.
        gl.flush()
        from.release(picture)
        if (picture.retired) forget(gl, picture)
    }

    private fun forget(gl: SharingGl, picture: SharedPictures.Picture) {
        val made = imported.remove(picture) ?: return
        // Skia adopted the texture: closing the image deletes it.
        made.image.close()
        gl.deleteSemaphore(made.ready)
        gl.deleteSemaphore(made.done)
        gl.deleteMemoryObject(made.memory)
        ImportedHandles.letGo(picture)
    }

    /** Hands back the picture shown and forgets every one imported, as the window's frame ends, else at once. */
    private fun letGo() {
        val gl = gl ?: return
        val window = window ?: return
        val from = source
        val before = shown
        shown = null
        missed?.let(from::refuse)
        missed = null
        tries = 0
        // Those imported until now: a source shown next imports its own in the same frame, which stay.
        val leaving = imported.keys.toList()
        window.free {
            before?.let { handBack(gl, from, it) }
            for (picture in leaving) forget(gl, picture)
        }
    }

    /**
     * Imports [picture]'s memory and semaphores into the window's context by the platform's handles
     * ([SharedPictures.Transport], [SharingGl.imports]); null where OpenGL did not.
     */
    private fun import(gl: SharingGl, skia: org.jetbrains.skia.DirectContext, picture: SharedPictures.Picture): Imported? {
        val made = gl.imports(picture.width, picture.height, picture.memorySize, ImportedHandles.of(picture))
        if (made == null) ImportedHandles.letGo(picture)
        // Skia keeps its own record of what is bound; the texture bound here behind it is forgotten.
        skia.resetGLAll()
        if (made == null) return null
        val image = Image.adoptTextureFrom(
            skia, BackendTexture.makeGL(picture.width, picture.height, false, made.texture.toInt(), GL_TEXTURE_2D.toInt(), GL_RGBA8.toInt()),
            SurfaceOrigin.TOP_LEFT, ColorType.RGBA_8888,
        )
        return Imported(made.memory, made.texture, made.ready, made.done, image)
    }

    companion object {
        /** How many frames in a row try a picture's import of themselves before it is reported; those drawn after try it too. */
        private const val TRIES = 10

        /** The nodes showing pictures now, which a source's newer picture has draw again. */
        private val attached = LinkedHashSet<SharedPicturesNode>()

        /** On the main thread: has each node whose source finished a picture since draw again. */
        fun newer() {
            for (node in attached) if (node.source.finished != node.taken) node.invalidateDraw()
        }
    }
}

/** The handles of the pictures shown in this program's windows, by this system's rule for closing them. On the main thread. */
internal object ImportedHandles {
    private val kept: PictureHandles? by lazy { systemHandles?.let(::PictureHandles) }
    private var sweeping = false

    fun of(picture: SharedPictures.Picture): SharedPictures.Handles = kept?.of(picture) ?: picture.takeHandles()

    /** A view has deleted what OpenGL made of [picture]'s handles. */
    @OptIn(DelicateCoroutinesApi::class)
    fun letGo(picture: SharedPictures.Picture) {
        val kept = kept ?: return
        kept.letGo(picture)
        if (sweeping) return
        sweeping = true
        // Looks now and then for pictures gone while no view had them, as long as there are such.
        GlobalScope.launch(DesktopNativeMainThread.dispatcher) {
            do delay(SWEEP_MS) while (kept.sweep())
            sweeping = false
        }
    }

    private const val SWEEP_MS = 5_000L
}
