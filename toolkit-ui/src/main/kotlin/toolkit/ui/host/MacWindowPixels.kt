package toolkit.ui.host

import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import toolkit.lwjgl.NativeFunction
import toolkit.lwjgl.NativeFunction.Type
import toolkit.ui.host.Objc.id
import toolkit.ui.host.Objc.long
import java.awt.Window
import java.awt.image.BufferedImage

/**
 * A window's own pixels on macOS, wherever it stands, off every screen as well: macOS's counterpart of Windows'
 * PrintWindow and X11's kept pixmaps (X11WindowPixels). The window server keeps every window's picture whole, its Metal
 * layers' too, wherever the window is, and hands a process its own windows' pictures without the screen-recording
 * permission another's need: the window is found among the process's own in the server's list (CGWindowListCopyWindowInfo)
 * by where it stands, which Quartz measures as AWT does, in points from the main screen's top left, and its picture is
 * taken (CGWindowListCreateImage) and drawn into pixels of its own (a CGBitmapContext).
 *
 * Not yet run on a Mac (platform-code.txt). CGWindowListCreateImage is deprecated since macOS 14 for ScreenCaptureKit,
 * which asks the person's permission even for a process's own windows; a first run on macOS 15 and later must check it
 * still answers there.
 */
object MacWindowPixels {
    private class Calls {
        private val graphics = Objc.load("CoreGraphics")

        private fun f(name: String, returns: Type, vararg arguments: Type) =
            NativeFunction(graphics.getFunctionAddress(name).also { check(it != 0L) { "CoreGraphics has no $name" } }, returns, *arguments)

        /** CFArrayRef CGWindowListCopyWindowInfo(CGWindowListOption, CGWindowID). */
        val copyWindowInfo = f("CGWindowListCopyWindowInfo", Type.POINTER, Type.UINT, Type.UINT)

        /** CGImageRef CGWindowListCreateImage(CGRect, CGWindowListOption, CGWindowID, CGWindowImageOption). */
        val createImage = f("CGWindowListCreateImage", Type.POINTER, Type.FOUR_DOUBLES, Type.UINT, Type.UINT, Type.UINT)
        val imageWidth = f("CGImageGetWidth", Type.ULONG, Type.POINTER)
        val imageHeight = f("CGImageGetHeight", Type.ULONG, Type.POINTER)
        val releaseImage = f("CGImageRelease", Type.VOID, Type.POINTER)
        val deviceRgb = f("CGColorSpaceCreateDeviceRGB", Type.POINTER)
        val releaseColorSpace = f("CGColorSpaceRelease", Type.VOID, Type.POINTER)

        /** CGContextRef CGBitmapContextCreate(data, width, height, bitsPerComponent, bytesPerRow, space, bitmapInfo). */
        val bitmapContext = f("CGBitmapContextCreate", Type.POINTER, Type.POINTER, Type.ULONG, Type.ULONG, Type.ULONG, Type.ULONG, Type.POINTER, Type.UINT)
        val drawImage = f("CGContextDrawImage", Type.VOID, Type.POINTER, Type.FOUR_DOUBLES, Type.POINTER)
        val releaseContext = f("CGContextRelease", Type.VOID, Type.POINTER)
    }

    private val calls: Calls? by lazy {
        if (!System.getProperty("os.name").orEmpty().startsWith("Mac")) null else runCatching { Calls() }.getOrNull()
    }

    /** Whether windows' pixels can be read here. */
    val available: Boolean get() = calls != null

    /**
     * [window], [width] by [height] device pixels, as the window server keeps its picture, its frame's shadow left out;
     * fails where it cannot be read.
     */
    fun image(window: Window, width: Int, height: Int): BufferedImage {
        val calls = checkNotNull(calls) { "windows cannot be read here" }
        require(width > 0 && height > 0) { "the window is ${width}x$height" }
        val number = checkNotNull(Objc.pool { windowNumber(calls, window) }) { "the window server lists no window of this process at ${window.bounds}" }
        MemoryStack.stackPush().use { stack ->
            // CGRectNull: the window's own bounds.
            val whole = stack.doubles(Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, 0.0, 0.0)
            val picture = calls.createImage.call(
                MemoryUtil.memAddress(whole), INCLUDING_WINDOW.toLong(), number, (BOUNDS_IGNORE_FRAMING or BEST_RESOLUTION).toLong(),
            )
            check(picture != 0L && calls.imageWidth.call(picture) > 0) { "the window server gave no picture of window $number" }
            val pixels = MemoryUtil.memAlloc(width * height * 4)
            val space = calls.deviceRgb.call()
            try {
                // B, G, R, A in memory, as an int read little-endian is 0xAARRGGBB.
                val context = calls.bitmapContext.call(
                    MemoryUtil.memAddress(pixels), width.toLong(), height.toLong(), 8L, width * 4L, space,
                    (PREMULTIPLIED_FIRST or BYTE_ORDER_32_LITTLE).toLong(),
                )
                check(context != 0L) { "CGBitmapContextCreate failed for ${width}x$height" }
                try {
                    calls.drawImage.call(context, MemoryUtil.memAddress(stack.doubles(0.0, 0.0, width.toDouble(), height.toDouble())), picture)
                } finally {
                    calls.releaseContext.call(context)
                }
                val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
                val row = IntArray(width)
                val ints = pixels.asIntBuffer()
                for (y in 0 until height) {
                    ints.get(y * width, row)
                    image.setRGB(0, y, width, 1, row, 0, width)
                }
                return image
            } finally {
                calls.releaseColorSpace.call(space)
                MemoryUtil.memFree(pixels)
                calls.releaseImage.call(picture)
            }
        }
    }

    /** [window]'s number in the window server: the one of this process's windows that stands where AWT says it does. */
    private fun windowNumber(calls: Calls, window: Window): Long? {
        val list = calls.copyWindowInfo.call(ALL.toLong(), 0L)
        if (list == 0L) return null
        try {
            val pid = ProcessHandle.current().pid()
            val bounds = window.bounds
            for (i in 0 until Objc.integer(list, "count")) {
                val info = Objc.obj(list, "objectAtIndex:", long(i))
                if (number(info, "kCGWindowOwnerPID")?.let { Objc.integer(it, "longLongValue") } != pid) continue
                val at = Objc.obj(info, "objectForKey:", id(Objc.string("kCGWindowBounds")))
                if (at == 0L) continue
                fun side(name: String) = number(at, name)?.let { Math.round(Objc.double(it, "doubleValue")).toInt() }
                if (side("X") == bounds.x && side("Y") == bounds.y && side("Width") == bounds.width && side("Height") == bounds.height) {
                    return number(info, "kCGWindowNumber")?.let { Objc.integer(it, "unsignedLongLongValue") }
                }
            }
            return null
        } finally {
            Objc.release(list)
        }
    }

    /** The NSNumber under [key] in the dictionary [dictionary], or null. */
    private fun number(dictionary: Long, key: String): Long? =
        Objc.obj(dictionary, "objectForKey:", id(Objc.string(key))).takeIf { it != 0L }

    private const val ALL = 0
    private const val INCLUDING_WINDOW = 1 shl 3
    private const val BOUNDS_IGNORE_FRAMING = 1 shl 0
    private const val BEST_RESOLUTION = 1 shl 3
    private const val PREMULTIPLIED_FIRST = 2
    private const val BYTE_ORDER_32_LITTLE = 2 shl 12
}
