package toolkit.ui.host

import org.jetbrains.skia.BackendRenderTarget
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.Surface
import org.jetbrains.skia.SurfaceColorFormat
import org.jetbrains.skia.SurfaceOrigin
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil.memAddress
import org.lwjgl.system.jawt.JAWT
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_DrawingSurface_FreeDrawingSurfaceInfo
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_DrawingSurface_GetDrawingSurfaceInfo
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_DrawingSurface_Lock
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_DrawingSurface_Unlock
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_FreeDrawingSurface
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_GetAWT
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_GetDrawingSurface
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_LOCK_ERROR
import org.lwjgl.system.jawt.JAWTFunctions.JAWT_VERSION_9
import toolkit.ui.host.Objc.bool
import toolkit.ui.host.Objc.double
import toolkit.ui.host.Objc.fourDoubles
import toolkit.ui.host.Objc.id
import toolkit.ui.host.Objc.long
import toolkit.ui.host.Objc.twoDoubles
import java.awt.Canvas
import javax.swing.SwingUtilities
import kotlin.math.roundToInt

/**
 * The GPU the interface draws on, on macOS: the system's default Metal device, one command queue, and Skia's context
 * on them. Made by the first window that shows, on AWT's event thread, and used only there.
 */
internal class MetalDevice private constructor() {
    val device: Long
    val queue: Long
    val skia: DirectContext

    init {
        val metal = Objc.load("Metal")
        val create = toolkit.lwjgl.NativeFunction(
            metal.getFunctionAddress("MTLCreateSystemDefaultDevice").also { check(it != 0L) { "Metal has no MTLCreateSystemDefaultDevice" } },
            toolkit.lwjgl.NativeFunction.Type.POINTER,
        )
        // Returned retained (a create function): kept for as long as the program runs.
        device = create.call().also { check(it != 0L) { "this Mac has no Metal device" } }
        queue = Objc.obj(device, "newCommandQueue").also { check(it != 0L) { "the Metal device made no command queue" } }
        skia = DirectContext.makeMetal(device, queue)
        // Views' pictures come as Metal objects of this device, named by its registry ID ([MetalPicturesNode]).
        val registry = Objc.integer(device, "registryID")
        InterfaceDevice.found(toolkit.pictures.SharedPictures.Device(ByteArray(8) { (registry ushr (8 * it)).toByte() }, ByteArray(0)))
    }

    companion object {
        private var made: MetalDevice? = null

        /** The interface's Metal device, made by the first window that asks. */
        fun get(): MetalDevice = made ?: MetalDevice().also { made = it }

        /** The interface's Metal device, once a window has made it. */
        val current: MetalDevice? get() = made
    }
}

/**
 * A window's surface on macOS: a Core Animation Metal layer (CAMetalLayer) set as [canvas]'s layer through AWT's native
 * interface (JAWT's layer surfaces), which AWT places in its window's own layer; each frame Skia draws into the layer's
 * next drawable on the [MetalDevice] and the drawable is presented with it. The layer's pixels are the window's device
 * pixels ([deviceSize]), at the screen's backing scale. Made, used and closed on AWT's event thread.
 */
internal class MetalSurface(private val canvas: Canvas) : InterfaceSurface {
    private val gpu = MetalDevice.get()
    private val layer: Long

    override var width = 0
        private set
    override var height = 0
        private set

    /** This frame's drawable (retained) and Skia's surface on its texture, from [fit] until [present]. */
    private var drawable = 0L
    private var target: BackendRenderTarget? = null
    override var surface: Surface? = null
        private set

    /** The scale of the screen the window stands on: device pixels a point. */
    private val scale: Double get() = canvas.graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0

    init {
        layer = Objc.pool {
            Objc.retain(Objc.obj(Objc.cls("CAMetalLayer", framework = "QuartzCore"), "layer"))
        }
        check(layer != 0L) { "no CAMetalLayer was made" }
        Objc.call(layer, "setDevice:", id(gpu.device))
        Objc.call(layer, "setPixelFormat:", long(MTL_PIXEL_FORMAT_BGRA8_UNORM))
        // Readable, as a capture reads a frame back ([SceneWindow.capture]).
        Objc.call(layer, "setFramebufferOnly:", bool(false))
        Objc.call(layer, "setOpaque:", bool(true))
        Objc.call(layer, "setContentsScale:", double(scale))
        withSurfaceLayers { layers -> Objc.call(layers, "setLayer:", id(layer)) }
    }

    override fun deviceSize(): Pair<Int, Int> =
        (canvas.width * scale).roundToInt().coerceAtLeast(1) to (canvas.height * scale).roundToInt().coerceAtLeast(1)

    /** Metal has no context to make current: every window draws through the one queue. */
    override fun makeCurrent() {}

    override fun fit(deviceWidth: Int, deviceHeight: Int): Boolean {
        val changed = deviceWidth != width || deviceHeight != height
        if (changed) {
            width = deviceWidth.coerceAtLeast(1)
            height = deviceHeight.coerceAtLeast(1)
            // A drawable of the old size, taken but not drawn yet, goes: the frame takes one of the new size.
            drop()
            MemoryStack.stackPush().use { stack ->
                Objc.call(layer, "setDrawableSize:", twoDoubles(memAddress(stack.doubles(width.toDouble(), height.toDouble()))))
            }
            Objc.call(layer, "setContentsScale:", double(scale))
            place()
        }
        if (surface == null) take()
        return changed
    }

    /** Takes the layer's next drawable and makes Skia's surface on its texture. */
    private fun take() {
        val (taken, texture) = Objc.pool {
            // nextDrawable waits a second at most for one the compositor has done with, then gives none.
            var next = 0L
            repeat(3) { if (next == 0L) next = Objc.obj(layer, "nextDrawable") }
            check(next != 0L) { "the window's layer gave no drawable to draw on" }
            Objc.retain(next) to Objc.obj(next, "texture")
        }
        drawable = taken
        val made = BackendRenderTarget.makeMetal(width, height, texture)
        target = made
        surface = Surface.makeFromBackendRenderTarget(gpu.skia, made, SurfaceOrigin.TOP_LEFT, SurfaceColorFormat.BGRA_8888, ColorSpace.sRGB)
    }

    override fun present() {
        val drawn = surface ?: return
        gpu.skia.flushAndSubmit(drawn, false)
        // Presented by a command buffer after Skia's on the same queue: once what Skia drew has been.
        Objc.pool {
            val buffer = Objc.obj(gpu.queue, "commandBuffer")
            Objc.call(buffer, "presentDrawable:", id(drawable))
            Objc.call(buffer, "commit")
        }
        drop()
    }

    override fun offscreen(width: Int, height: Int, parts: List<(org.jetbrains.skia.Canvas) -> Unit>) {
        val made = surface?.makeSurface(width, height) ?: return
        made.use {
            for (part in parts) {
                it.canvas.clear(0)
                part(it.canvas)
                gpu.skia.flushAndSubmit(it, false)
            }
        }
    }

    /** Lets go of this frame's surface and drawable. */
    private fun drop() {
        surface?.close()
        surface = null
        target?.close()
        target = null
        Objc.release(drawable)
        drawable = 0L
    }

    /** Places the layer over the canvas in its window: AWT's layer surfaces flip the window's coordinates to the layer's. */
    private fun place() {
        val window = SwingUtilities.getWindowAncestor(canvas) ?: return
        val at = SwingUtilities.convertPoint(canvas, 0, 0, window)
        val insets = window.insets
        MemoryStack.stackPush().use { stack ->
            val rect = stack.doubles((at.x - insets.left).toDouble(), (at.y - insets.top).toDouble(), canvas.width.toDouble(), canvas.height.toDouble())
            withSurfaceLayers { layers -> Objc.call(layers, "setBounds:", fourDoubles(memAddress(rect))) }
        }
    }

    /** Runs [work] with [canvas]'s layer surfaces (JAWT_SurfaceLayers), its drawing surface locked. */
    private fun withSurfaceLayers(work: (Long) -> Unit) = MemoryStack.stackPush().use { stack ->
        // Version 9 alone: macOS's JAWT gives layer surfaces from 1.7 on and refuses 9 with JAWT_MACOSX_USE_CALAYER (jawt.m).
        val awt = JAWT.calloc(stack).version(JAWT_VERSION_9)
        check(JAWT_GetAWT(awt)) { "AWT offers no native drawing surfaces" }
        val drawing = checkNotNull(JAWT_GetDrawingSurface(canvas, awt.GetDrawingSurface())) { "the window has no drawing surface" }
        try {
            check(JAWT_DrawingSurface_Lock(drawing, drawing.Lock()) and JAWT_LOCK_ERROR == 0) { "the window's drawing surface could not be locked" }
            try {
                val info = checkNotNull(JAWT_DrawingSurface_GetDrawingSurfaceInfo(drawing, drawing.GetDrawingSurfaceInfo())) { "the window has no drawing surface information" }
                try {
                    Objc.pool { work(info.platformInfo()) }
                } finally {
                    JAWT_DrawingSurface_FreeDrawingSurfaceInfo(info, drawing.FreeDrawingSurfaceInfo())
                }
            } finally {
                JAWT_DrawingSurface_Unlock(drawing, drawing.Unlock())
            }
        } finally {
            JAWT_FreeDrawingSurface(drawing, awt.FreeDrawingSurface())
        }
    }

    override fun close() {
        drop()
        gpu.skia.flush()
        gpu.skia.submit(true)
        runCatching { withSurfaceLayers { layers -> Objc.call(layers, "setLayer:", id(0L)) } }
        Objc.release(layer)
    }

    private companion object {
        /** MTLPixelFormatBGRA8Unorm: the layer's pixels, as Core Animation composes them. */
        const val MTL_PIXEL_FORMAT_BGRA8_UNORM = 80L
    }
}
