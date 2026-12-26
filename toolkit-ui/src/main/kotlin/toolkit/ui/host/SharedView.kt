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
import org.jetbrains.skia.BackendTexture
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.SurfaceOrigin
import org.lwjgl.opengl.EXTMemoryObject
import org.lwjgl.opengl.EXTMemoryObjectFD
import org.lwjgl.opengl.EXTMemoryObjectWin32
import org.lwjgl.opengl.EXTSemaphore
import org.lwjgl.opengl.EXTSemaphoreFD
import org.lwjgl.opengl.EXTSemaphoreWin32
import org.lwjgl.opengl.GL11
import org.lwjgl.system.JNI
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.windows.WindowsLibrary
import toolkit.lwjgl.LwjglSetup
import toolkit.pictures.SharedPictures

/**
 * Shows the pictures another graphics API draws on the interface's device ([SharedPictures]), a view's Vulkan frames,
 * in this window's own surface: each picture pixel for pixel, at the size the view is laid out at, which the pictures
 * are drawn at from then on; the newest finished as each frame draws, under whatever the interface draws above it.
 * Only in a [SceneWindow], whose OpenGL context reads them, or on macOS its Metal device copies them.
 */
@Composable
fun SharedView(pictures: SharedPictures, modifier: Modifier = Modifier) {
    // macOS's interface draws with Metal, which copies the pictures ([MetalPicturesElement]); elsewhere OpenGL imports them.
    val shown = if (org.lwjgl.system.Platform.get() == org.lwjgl.system.Platform.MACOSX) MetalPicturesElement(pictures) else SharedPicturesElement(pictures)
    Box(modifier.then(shown))
}

/**
 * Has the interface draw again, from any thread: a source shown in a [SharedView] has finished a picture, which the
 * interface's next frame takes. A source that draws only when what it shows changes says so after each picture; one
 * drawing every frame need not.
 */
fun showNewerPictures() = InterfaceFrames.request()

private data class SharedPicturesElement(val pictures: SharedPictures) : ModifierNodeElement<SharedPicturesNode>() {
    override fun create() = SharedPicturesNode(pictures)
    override fun update(node: SharedPicturesNode) = node.show(pictures)
}

/**
 * The pictures of one source the interface's OpenGL context has imported, and the one it shows. On AWT's event thread:
 * as frames start ([InterfaceFrames.watch]), as its window draws, with the context current, and as frames end
 * ([InterfaceFrames.afterFrame]).
 */
private class SharedPicturesNode(private var source: SharedPictures) : Modifier.Node(), DrawModifierNode, LayoutAwareModifierNode, InterfaceFrames.Watcher {
    private class Imported(val memory: Int, val texture: Int, val ready: Int, val done: Int, val image: Image)

    private val imported = HashMap<SharedPictures.Picture, Imported>()
    private var shown: SharedPictures.Picture? = null

    /** The count of pictures the source had finished when this last took one. */
    private var taken = -1L

    fun show(pictures: SharedPictures) {
        if (pictures === source) return
        letGo()
        source = pictures
        taken = -1L
        invalidateDraw()
    }

    override fun onAttach() = InterfaceFrames.watch(this)

    override fun onDetach() {
        InterfaceFrames.unwatch(this)
        letGo()
    }

    override fun onRemeasured(size: IntSize) = source.resize(size.width, size.height)

    /** As a frame starts, its composition run: draws again where the source has finished a picture since. */
    override fun frameStarts() {
        if (source.finished != taken) invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val image = newest() ?: return
        // Drawn as it is, unscaled: a picture of the size before a resize stands at its corner until the next comes.
        drawContext.canvas.nativeCanvas.drawImage(image, 0f, 0f)
    }

    /** The newest picture, taken and waited for as the frame draws; the one before handed back as the frame ends. */
    private fun newest(): Image? {
        val gl = GlContext.current ?: return null
        taken = source.finished
        val newer = source.takeNewer()
        if (newer != null) {
            val made = imported.getOrPut(newer) { import(gl, newer) }
            // The GPU reads it once the producer's drawing into it has ended.
            MemoryStack.stackPush().use { stack ->
                EXTSemaphore.glWaitSemaphoreEXT(made.ready, stack.mallocInt(0), stack.ints(made.texture), stack.ints(EXTSemaphore.GL_LAYOUT_SHADER_READ_ONLY_EXT))
            }
            val before = shown
            if (before != null) {
                val from = source
                InterfaceFrames.afterFrame { handBack(from, before) }
            }
            shown = newer
            // Pictures of a size the source has drawn its last of, never to come again: the one handed back goes as it is.
            for (stale in imported.keys.filter { it.retired && it !== newer && it !== before }) forget(stale)
        }
        return shown?.let { imported[it]?.image }
    }

    /** Hands [picture] back to [from] once the frame's work reading it is submitted; forgets it where it never comes again. */
    private fun handBack(from: SharedPictures, picture: SharedPictures.Picture) {
        val made = imported[picture] ?: return
        MemoryStack.stackPush().use { stack ->
            EXTSemaphore.glSignalSemaphoreEXT(made.done, stack.mallocInt(0), stack.ints(made.texture), stack.ints(EXTSemaphore.GL_LAYOUT_SHADER_READ_ONLY_EXT))
        }
        // Submitted before the producer waits on it.
        GL11.glFlush()
        from.release(picture)
        if (picture.retired) forget(picture)
    }

    private fun forget(picture: SharedPictures.Picture) {
        val made = imported.remove(picture) ?: return
        made.image.close()
        EXTSemaphore.glDeleteSemaphoresEXT(made.ready)
        EXTSemaphore.glDeleteSemaphoresEXT(made.done)
        EXTMemoryObject.glDeleteMemoryObjectsEXT(made.memory)
    }

    /** Hands back the picture shown and forgets every one imported, as the frame ends. */
    private fun letGo() {
        val from = source
        val before = shown
        shown = null
        // Those imported until now: a source shown next imports its own in the same frame, which stay.
        val leaving = imported.keys.toList()
        InterfaceFrames.afterFrame {
            before?.let { handBack(from, it) }
            for (picture in leaving) forget(picture)
        }
        InterfaceFrames.request()
    }

    /**
     * Imports [picture]'s memory and semaphores into the interface's context, by Windows handle or file descriptor as the
     * platform shares them ([SharedPictures.Transport]). OpenGL owns a file descriptor it imports, and closes it
     * (EXT_external_objects_fd). A Windows handle it does not (EXT_external_objects_win32): each is closed here once
     * imported ([ImportedHandles]), what it names living on in the object OpenGL made of it.
     */
    private fun import(gl: GlContext, picture: SharedPictures.Picture): Imported {
        val transport = checkNotNull(gl.transport) { "the interface imports no shared pictures" }
        val handles = picture.takeHandles()
        val memory = EXTMemoryObject.glCreateMemoryObjectsEXT()
        // One image's own memory, as the producer allocated it.
        EXTMemoryObject.glMemoryObjectParameteriEXT(memory, EXTMemoryObject.GL_DEDICATED_MEMORY_OBJECT_EXT, GL11.GL_TRUE)
        when (transport) {
            SharedPictures.Transport.WIN32_HANDLE ->
                EXTMemoryObjectWin32.glImportMemoryWin32HandleEXT(memory, picture.memorySize, EXTMemoryObjectWin32.GL_HANDLE_TYPE_OPAQUE_WIN32_EXT, handles.memory).also { ImportedHandles.close(handles.memory) }
            SharedPictures.Transport.FILE_DESCRIPTOR ->
                EXTMemoryObjectFD.glImportMemoryFdEXT(memory, picture.memorySize, EXTMemoryObjectFD.GL_HANDLE_TYPE_OPAQUE_FD_EXT, handles.memory.toInt())
            SharedPictures.Transport.METAL -> error("OpenGL imports no Metal objects: macOS shows pictures with Metal")
        }
        val texture = GL11.glGenTextures()
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture)
        EXTMemoryObject.glTexStorageMem2DEXT(GL11.GL_TEXTURE_2D, 1, GL11.GL_RGBA8, picture.width, picture.height, memory, 0L)
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
        fun semaphore(handle: Long): Int = EXTSemaphore.glGenSemaphoresEXT().also { made ->
            when (transport) {
                SharedPictures.Transport.WIN32_HANDLE ->
                    EXTSemaphoreWin32.glImportSemaphoreWin32HandleEXT(made, EXTMemoryObjectWin32.GL_HANDLE_TYPE_OPAQUE_WIN32_EXT, handle).also { ImportedHandles.close(handle) }
                SharedPictures.Transport.FILE_DESCRIPTOR ->
                    EXTSemaphoreFD.glImportSemaphoreFdEXT(made, EXTMemoryObjectFD.GL_HANDLE_TYPE_OPAQUE_FD_EXT, handle.toInt())
                SharedPictures.Transport.METAL -> error("OpenGL imports no Metal objects: macOS shows pictures with Metal")
            }
        }
        val ready = semaphore(handles.ready)
        val done = semaphore(handles.done)
        // Skia keeps its own record of what is bound; the texture bound here behind it is forgotten.
        gl.skia.resetGLAll()
        val image = Image.adoptTextureFrom(
            gl.skia, BackendTexture.makeGL(picture.width, picture.height, false, texture, GL11.GL_TEXTURE_2D, GL11.GL_RGBA8),
            SurfaceOrigin.TOP_LEFT, ColorType.RGBA_8888,
        )
        return Imported(memory, texture, ready, done, image)
    }
}

/**
 * The Windows handles OpenGL has imported, which stay the program's to close: neither the import nor the end of what
 * OpenGL made of a handle closes it (measured on NVIDIA's driver 621.14, for memory and semaphores), and one left open
 * keeps what it names. Closed right after the import, it is not closed again by the driver.
 */
internal object ImportedHandles {
    private val closeHandle: Long by lazy {
        LwjglSetup.ensure()
        WindowsLibrary("kernel32").getFunctionAddress("CloseHandle")
    }

    /** Closes [handle]; false where it is no open handle. On Windows only. */
    fun close(handle: Long): Boolean = JNI.invokePI(handle, closeHandle) != 0
}
