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
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.launch
import androidx.compose.runtime.withFrameNanos
import org.jetbrains.skia.BackendTexture
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.SurfaceOrigin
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
     * GL_EXT_semaphore_fd on Linux, GL_EXT_memory_object_win32 and GL_EXT_semaphore_win32 on Windows.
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
        // As each frame starts, its composition run: draws again where the source has finished a picture since, as the
        // JVM's views are told at every frame (InterfaceFrames.watch).
        coroutineScope.launch {
            while (true) withFrameNanos { if (source.finished != taken) invalidateDraw() }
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
        taken = source.finished
        val newer = source.takeNewer()
        if (newer != null) {
            val made = imported.getOrPut(newer) { import(gl, skia, newer) }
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
    }

    /** Hands back the picture shown and forgets every one imported, as the window's frame ends, else at once. */
    private fun letGo() {
        val gl = gl ?: return
        val window = window ?: return
        val from = source
        val before = shown
        shown = null
        // Those imported until now: a source shown next imports its own in the same frame, which stay.
        val leaving = imported.keys.toList()
        window.free {
            before?.let { handBack(gl, from, it) }
            for (picture in leaving) forget(gl, picture)
        }
    }

    /**
     * Imports [picture]'s memory and semaphores into the window's context by the platform's handles
     * ([SharedPictures.Transport]). Each handle is closed by it: a file descriptor by OpenGL, which owns it from then, a
     * Windows handle by the import itself ([importMemoryHandle], [importSemaphoreHandle]).
     */
    private fun import(gl: SharingGl, skia: org.jetbrains.skia.DirectContext, picture: SharedPictures.Picture): Imported {
        val handles = picture.takeHandles()
        val memory = gl.createMemoryObject()
        // One image's own memory, as the producer allocated it.
        gl.dedicated(memory)
        gl.importMemory(memory, picture.memorySize, handles.memory)
        val texture = gl.genTexture()
        gl.bindTexture(texture)
        gl.texStorageMem(picture.width, picture.height, memory)
        gl.bindTexture(0u)
        val ready = gl.genSemaphore().also { gl.importSemaphore(it, handles.ready) }
        val done = gl.genSemaphore().also { gl.importSemaphore(it, handles.done) }
        // Skia keeps its own record of what is bound; the texture bound here behind it is forgotten.
        skia.resetGLAll()
        val image = Image.adoptTextureFrom(
            skia, BackendTexture.makeGL(picture.width, picture.height, false, texture.toInt(), GL_TEXTURE_2D.toInt(), GL_RGBA8.toInt()),
            SurfaceOrigin.TOP_LEFT, ColorType.RGBA_8888,
        )
        return Imported(memory, texture, ready, done, image)
    }

    companion object {
        /** The nodes showing pictures now, which a source's newer picture has draw again. */
        private val attached = LinkedHashSet<SharedPicturesNode>()

        /** On the main thread: has each node whose source finished a picture since draw again. */
        fun newer() {
            for (node in attached) if (node.source.finished != node.taken) node.invalidateDraw()
        }
    }
}
