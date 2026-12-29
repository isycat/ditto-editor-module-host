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
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.windows.WindowsLibrary
import toolkit.lwjgl.LwjglSetup
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type.INT
import toolkit.lwjgl.NativeFunction.Type.POINTER
import toolkit.lwjgl.NativeFunction.Type.UINT
import toolkit.pictures.PictureHandles
import toolkit.pictures.SharedPictures
import java.lang.ref.WeakReference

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

    /** A picture taken that OpenGL did not import, tried again as each frame draws until it does or the source draws at another size. */
    private var missed: SharedPictures.Picture? = null

    /** How often an import failed in a row, and what of. */
    private var tries = 0
    private var failure: String? = null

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
        if (source.finished != taken || missed != null && tries < TRIES) invalidateDraw()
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
        val newer = missed?.takeUnless { it.retired } ?: takeNewer()
        val made = newer?.let { imported[it] ?: import(gl, it)?.also { made -> imported[it] = made } }
        if (newer != null && made == null) {
            // Neither shown nor handed back: the producer would wait for good on a semaphore this never signals.
            missed = newer
            if (++tries < TRIES) InterfaceFrames.request()
            else if (tries == TRIES) toolkit.crash.Crashes.exception(Thread.currentThread(), IllegalStateException("a view's picture of ${newer.width} by ${newer.height} was not imported: $failure"), ends = false)
        } else if (newer != null && made != null) {
            missed = null
            tries = 0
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

    /** What the source finished since, any it never draws at again given up first. */
    private fun takeNewer(): SharedPictures.Picture? {
        missed?.let(source::refuse)
        missed = null
        taken = source.finished
        return source.takeNewer()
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
        ImportedHandles.letGo(picture)
    }

    /** Hands back the picture shown and forgets every one imported, as the frame ends. */
    private fun letGo() {
        val from = source
        val before = shown
        shown = null
        missed?.let(from::refuse)
        missed = null
        tries = 0
        // Those imported until now: a source shown next imports its own in the same frame, which stay.
        val leaving = imported.keys.toList()
        InterfaceFrames.afterFrame {
            before?.let { handBack(from, it) }
            for (picture in leaving) forget(picture)
        }
        InterfaceFrames.request()
    }

    /** [picture] in the interface's context; null where OpenGL did not import it, which it says by its error alone ([failure]). */
    private fun import(gl: GlContext, picture: SharedPictures.Picture): Imported? {
        val transport = checkNotNull(gl.transport) { "the interface imports no shared pictures" }
        // Errors from before are not the import's.
        glErrors()
        val made = objects(transport, picture)
        failure = made.failed
        if (made.failed != null) {
            made.delete()
            ImportedHandles.letGo(picture)
        }
        // Skia keeps its own record of what is bound; the texture bound behind it is forgotten.
        gl.skia.resetGLAll()
        if (made.failed != null) return null
        val image = Image.adoptTextureFrom(
            gl.skia, BackendTexture.makeGL(picture.width, picture.height, false, made.texture, GL11.GL_TEXTURE_2D, GL11.GL_RGBA8),
            SurfaceOrigin.TOP_LEFT, ColorType.RGBA_8888,
        )
        return Imported(made.memory, made.texture, made.ready, made.done, image)
    }

    /** OpenGL's objects for a picture, and what making them failed at, where it did. */
    private class Objects(val memory: Int, val texture: Int, val ready: Int, val done: Int, val failed: String?) {
        fun delete() {
            GL11.glDeleteTextures(texture)
            EXTSemaphore.glDeleteSemaphoresEXT(ready)
            EXTSemaphore.glDeleteSemaphoresEXT(done)
            EXTMemoryObject.glDeleteMemoryObjectsEXT(memory)
        }
    }

    /**
     * Imports [picture]'s memory and semaphores, by Windows handle or file descriptor as the platform shares them
     * ([SharedPictures.Transport]). OpenGL owns a file descriptor it imports, and closes it (EXT_external_objects_fd). A
     * Windows handle it does not (EXT_external_objects_win32): [ImportedHandles] keeps those open until the picture never
     * comes again, and closes them then (EDITOR-192).
     */
    private fun objects(transport: SharedPictures.Transport, picture: SharedPictures.Picture): Objects {
        var failed: String? = null
        fun step(what: String) {
            val errors = glErrors()
            if (errors != null && failed == null) failed = "$what gave $errors"
        }
        val handles = if (transport == SharedPictures.Transport.WIN32_HANDLE) ImportedHandles.of(picture) else picture.takeHandles()
        val memory = EXTMemoryObject.glCreateMemoryObjectsEXT()
        // One image's own memory, as the producer allocated it.
        EXTMemoryObject.glMemoryObjectParameteriEXT(memory, EXTMemoryObject.GL_DEDICATED_MEMORY_OBJECT_EXT, GL11.GL_TRUE)
        when (transport) {
            SharedPictures.Transport.WIN32_HANDLE ->
                EXTMemoryObjectWin32.glImportMemoryWin32HandleEXT(memory, picture.memorySize, EXTMemoryObjectWin32.GL_HANDLE_TYPE_OPAQUE_WIN32_EXT, handles.memory)
            SharedPictures.Transport.FILE_DESCRIPTOR ->
                EXTMemoryObjectFD.glImportMemoryFdEXT(memory, picture.memorySize, EXTMemoryObjectFD.GL_HANDLE_TYPE_OPAQUE_FD_EXT, handles.memory.toInt())
            SharedPictures.Transport.METAL -> error("OpenGL imports no Metal objects: macOS shows pictures with Metal")
        }
        step("its memory")
        val texture = GL11.glGenTextures()
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture)
        EXTMemoryObject.glTexStorageMem2DEXT(GL11.GL_TEXTURE_2D, 1, GL11.GL_RGBA8, picture.width, picture.height, memory, 0L)
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
        step("its texture")
        fun semaphore(handle: Long): Int = EXTSemaphore.glGenSemaphoresEXT().also { made ->
            when (transport) {
                SharedPictures.Transport.WIN32_HANDLE -> EXTSemaphoreWin32.glImportSemaphoreWin32HandleEXT(made, EXTMemoryObjectWin32.GL_HANDLE_TYPE_OPAQUE_WIN32_EXT, handle)
                SharedPictures.Transport.FILE_DESCRIPTOR -> EXTSemaphoreFD.glImportSemaphoreFdEXT(made, EXTMemoryObjectFD.GL_HANDLE_TYPE_OPAQUE_FD_EXT, handle.toInt())
                SharedPictures.Transport.METAL -> error("OpenGL imports no Metal objects: macOS shows pictures with Metal")
            }
        }
        val ready = semaphore(handles.ready)
        val done = semaphore(handles.done)
        step("its semaphores")
        return Objects(memory, texture, ready, done, failed)
    }
}

/** How many frames in a row try a picture's import of themselves before it is reported; those drawn after try it too. */
private const val TRIES = 10

/** OpenGL's errors since it was last asked, as it numbers them; null for none. A context that is gone gives them without end. */
private fun glErrors(): String? =
    generateSequence { GL11.glGetError().takeIf { it != GL11.GL_NO_ERROR } }.take(8).toList().ifEmpty { null }?.joinToString { "0x" + it.toString(16) }

/** The Windows handles of the pictures shown in this program's windows ([PictureHandles]). On AWT's event thread; elsewhere there are none. */
internal object ImportedHandles {
    private val kept by lazy { PictureHandles(WindowsHandles) }

    /** Looks now and then for pictures gone while no view had them, as long as there are such. */
    private val sweeps by lazy {
        javax.swing.Timer(SWEEP_MS, null).apply {
            isRepeats = false
            addActionListener { if (kept.sweep()) restart() }
        }
    }

    fun of(picture: SharedPictures.Picture): SharedPictures.Handles = kept.of(picture)

    /** A view has deleted what OpenGL made of [picture]'s handles. */
    fun letGo(picture: SharedPictures.Picture) {
        if (SharedPictures.Transport.native != SharedPictures.Transport.WIN32_HANDLE) return
        kept.letGo(picture)
        sweeps.restart()
    }

    private const val SWEEP_MS = 5_000
}

/** This process's Windows handles. */
internal object WindowsHandles : PictureHandles.System {
    private val duplicate: NativeFunction
    private val close: Long
    private val compare: Long

    init {
        LwjglSetup.ensure()
        val kernel = WindowsLibrary("kernel32")
        duplicate = NativeFunction(kernel.getFunctionAddress("DuplicateHandle"), INT, POINTER, POINTER, POINTER, POINTER, UINT, INT, UINT)
        close = kernel.getFunctionAddress("CloseHandle")
        compare = WindowsLibrary("kernelbase").getFunctionAddress("CompareObjectHandles")
    }

    override fun twin(handle: Long): Long = MemoryStack.stackPush().use { stack ->
        val made = stack.callocPointer(1)
        val done = duplicate.call(THIS_PROCESS, handle, THIS_PROCESS, MemoryUtil.memAddress(made), 0L, 0L, DUPLICATE_SAME_ACCESS)
        if (done != 0L) made.get(0) else 0L
    }

    override fun same(one: Long, other: Long): Boolean = JNI.invokePPI(one, other, compare) != 0

    override fun close(handle: Long) {
        JNI.invokePI(handle, close)
    }

    override fun weakly(picture: SharedPictures.Picture): () -> SharedPictures.Picture? = WeakReference(picture)::get

    /** GetCurrentProcess's own answer, no handle to close. */
    private const val THIS_PROCESS = -1L
    private const val DUPLICATE_SAME_ACCESS = 2L
}
