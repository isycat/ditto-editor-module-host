package toolkit.ui.host

import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.IntSize
import org.jetbrains.skia.BackendRenderTarget
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import org.jetbrains.skia.SurfaceColorFormat
import org.jetbrains.skia.SurfaceOrigin
import toolkit.pictures.SharedPictures
import toolkit.ui.host.Objc.id
import toolkit.ui.host.Objc.long

/**
 * How a view's pictures show on macOS ([SharedView]): Skia's Kotlin bindings take no Metal texture to draw as an image,
 * so each new picture is copied on the GPU, on the interface's own queue, into a texture of the view's own that Skia draws
 * on ([BackendRenderTarget.makeMetal]), and Skia's picture of that is drawn as the frame draws. The copy waits for the
 * view's drawing to end on the GPU (its ready shared event at the picture's sequence) and hands the picture back as it
 * ends (its done event), so the view draws on at once; nothing waits on the CPU. How long the GPU spent on it is kept
 * ([MetalPictureCopy.gpuMilliseconds]).
 */
internal data class MetalPicturesElement(val pictures: SharedPictures) : ModifierNodeElement<MetalPicturesNode>() {
    override fun create() = MetalPicturesNode(pictures)
    override fun update(node: MetalPicturesNode) = node.show(pictures)
}

/** The GPU time the copies of views' pictures take on macOS, as the last one measured ([MetalPicturesNode]). */
object MetalPictureCopy {
    /** The last copy's GPU time, in milliseconds; NaN before one is measured, and where pictures are not copied. */
    @Volatile
    var gpuMilliseconds = Double.NaN
        internal set
}

/** One view's pictures as the interface's Metal device copies and shows them. On AWT's event thread, as frames draw. */
internal class MetalPicturesNode(private var source: SharedPictures) : androidx.compose.ui.Modifier.Node(), DrawModifierNode, LayoutAwareModifierNode, InterfaceFrames.Watcher {
    /** A picture's Metal objects, retained: its texture and its ready and done shared events. */
    private class Imported(val texture: Long, val ready: Long, val done: Long) {
        fun release() {
            Objc.release(texture)
            Objc.release(ready)
            Objc.release(done)
        }
    }

    private val imported = HashMap<SharedPictures.Picture, Imported>()

    /** The view's own copy, Skia's surface on it and its picture, as the last copy left them. */
    private var copy = 0L
    private var copyWidth = 0
    private var copyHeight = 0
    private var target: BackendRenderTarget? = null
    private var surface: Surface? = null
    private var image: Image? = null

    /** The last copy's command buffer (retained), whose GPU time is read once it has completed. */
    private var lastCopy = 0L

    /** The count of pictures the source had finished when this last took one. */
    private var taken = -1L

    fun show(pictures: SharedPictures) {
        if (pictures === source) return
        forgetAll()
        source = pictures
        taken = -1L
        invalidateDraw()
    }

    override fun onAttach() = InterfaceFrames.watch(this)

    override fun onDetach() {
        InterfaceFrames.unwatch(this)
        forgetAll()
        image?.close()
        image = null
        dropCopy()
        measure()
    }

    override fun onRemeasured(size: IntSize) = source.resize(size.width, size.height)

    override fun frameStarts() {
        if (source.finished != taken) invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val shown = newest() ?: return
        // Drawn as it is, unscaled: a picture of the size before a resize stands at its corner until the next comes.
        drawContext.canvas.nativeCanvas.drawImage(shown, 0f, 0f)
    }

    /** The newest picture's copy, copying one finished since the last frame. */
    private fun newest(): Image? {
        val gpu = MetalDevice.current ?: return image
        taken = source.finished
        val newer = source.takeNewer() ?: return image
        try {
            val made = imported.getOrPut(newer) { import(gpu, newer) }
            fit(gpu, newer.width, newer.height)
            copy(gpu, made, newer)
            image?.close()
            image = surface?.makeImageSnapshot()
        } finally {
            // Handed back at once: the copy signals its done event as it ends, which the view waits for on the GPU.
            source.release(newer)
            for (stale in imported.keys.filter { it.retired }) imported.remove(stale)?.release()
        }
        return image
    }

    /** The view's own texture and Skia's surface on it, at [width] × [height]. */
    private fun fit(gpu: MetalDevice, width: Int, height: Int) {
        if (copy != 0L && width == copyWidth && height == copyHeight) return
        dropCopy()
        copy = Objc.pool {
            val descriptor = Objc.obj(
                Objc.cls("MTLTextureDescriptor"), "texture2DDescriptorWithPixelFormat:width:height:mipmapped:",
                long(MTL_PIXEL_FORMAT_RGBA8_UNORM), long(width.toLong()), long(height.toLong()), Objc.bool(false),
            )
            Objc.call(descriptor, "setUsage:", long(MTL_TEXTURE_USAGE_SHADER_READ or MTL_TEXTURE_USAGE_RENDER_TARGET))
            Objc.call(descriptor, "setStorageMode:", long(MTL_STORAGE_MODE_PRIVATE))
            Objc.obj(gpu.device, "newTextureWithDescriptor:", id(descriptor))
        }
        check(copy != 0L) { "no texture for a view's picture" }
        copyWidth = width
        copyHeight = height
        val made = BackendRenderTarget.makeMetal(width, height, copy)
        target = made
        // The view draws plain sRGB bytes, as Skia's RGBA8 shows them.
        surface = Surface.makeFromBackendRenderTarget(gpu.skia, made, SurfaceOrigin.TOP_LEFT, SurfaceColorFormat.RGBA_8888, ColorSpace.sRGB)
    }

    /** Copies [picture] into the view's own texture on the interface's queue, between its ready and done events. */
    private fun copy(gpu: MetalDevice, made: Imported, picture: SharedPictures.Picture) = Objc.pool {
        measure()
        val buffer = Objc.obj(gpu.queue, "commandBuffer")
        Objc.call(buffer, "encodeWaitForEvent:value:", id(made.ready), long(picture.sequence))
        val blit = Objc.obj(buffer, "blitCommandEncoder")
        Objc.call(blit, "copyFromTexture:toTexture:", id(made.texture), id(copy))
        Objc.call(blit, "endEncoding")
        Objc.call(buffer, "encodeSignalEvent:value:", id(made.done), long(picture.sequence))
        Objc.call(buffer, "commit")
        lastCopy = Objc.retain(buffer)
    }

    /** Keeps the last copy's GPU time once its command buffer has completed, and lets it go. */
    private fun measure() {
        val buffer = lastCopy
        if (buffer == 0L) return
        // One still running as the next is copied goes unmeasured, rather than be waited for.
        if (Objc.integer(buffer, "status") == MTL_COMMAND_BUFFER_STATUS_COMPLETED) {
            val seconds = Objc.double(buffer, "GPUEndTime") - Objc.double(buffer, "GPUStartTime")
            if (seconds >= 0) MetalPictureCopy.gpuMilliseconds = seconds * 1000
        }
        Objc.release(buffer)
        lastCopy = 0L
    }

    private fun dropCopy() {
        surface?.close()
        surface = null
        target?.close()
        target = null
        Objc.release(copy)
        copy = 0L
    }

    private fun forgetAll() {
        for (made in imported.values) made.release()
        imported.clear()
    }

    /** [picture]'s Metal objects, which the interface owns from now; on the interface's device, or none can show it. */
    private fun import(gpu: MetalDevice, picture: SharedPictures.Picture): Imported {
        val handles = picture.takeHandles()
        val made = Imported(handles.memory, handles.ready, handles.done)
        val device = Objc.obj(made.texture, "device")
        if (Objc.integer(device, "registryID") != Objc.integer(gpu.device, "registryID")) {
            made.release()
            error("the view draws on another GPU than the interface")
        }
        return made
    }

    private companion object {
        const val MTL_PIXEL_FORMAT_RGBA8_UNORM = 70L
        const val MTL_TEXTURE_USAGE_SHADER_READ = 1L
        const val MTL_TEXTURE_USAGE_RENDER_TARGET = 4L
        const val MTL_STORAGE_MODE_PRIVATE = 2L
        const val MTL_COMMAND_BUFFER_STATUS_COMPLETED = 4L
    }
}
