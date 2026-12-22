@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.window.Window
import com.isycat.editormodule.host.HostDialogs
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.objcPtr
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import platform.AppKit.NSApplication
import platform.AppKit.NSApplicationActivationPolicy
import platform.AppKit.NSApplicationDelegateProtocol
import platform.AppKit.NSApplicationTerminateReply
import platform.AppKit.NSTerminateCancel
import platform.AppKit.NSTerminateNow
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowDelegateProtocol
import platform.darwin.CTL_KERN
import platform.darwin.KERN_PROC
import platform.darwin.KERN_PROC_PID
import platform.darwin.NSObject
import platform.darwin.kinfo_proc
import platform.darwin.sysctl
import platform.posix.getpid
import platform.posix.gettimeofday
import platform.posix.size_tVar
import platform.posix.timeval
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.readValue
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGRectNull
import platform.CoreGraphics.CGWindowListCreateImage
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.CoreGraphics.kCGWindowImageBestResolution
import platform.CoreGraphics.kCGWindowImageBoundsIgnoreFraming
import platform.CoreGraphics.kCGWindowListOptionIncludingWindow
import platform.posix.PATH_MAX
import platform.posix.getcwd
import toolkit.files.FilePath
import toolkit.ui.host.IdlePrefetched

/** macOS: Compose's own window on AppKit, AppKit's panels, and the kernel's record of the process. */
internal actual object NativeDesktop {
    actual fun workingDirectory(): FilePath? = memScoped {
        val buffer = allocArray<ByteVar>(PATH_MAX)
        getcwd(buffer, PATH_MAX.convert())?.toKString()?.let(FilePath::of)
    }

    actual fun millisSinceStart(): Long = memScoped {
        val info = alloc<kinfo_proc>()
        val size = alloc<size_tVar>()
        size.value = sizeOf<kinfo_proc>().convert()
        val name = allocArray<kotlinx.cinterop.IntVar>(4)
        name[0] = CTL_KERN
        name[1] = KERN_PROC
        name[2] = KERN_PROC_PID
        name[3] = getpid()
        sysctl(name, 4u, info.ptr, size.ptr, null, 0u)
        val started = info.kp_proc.p_un.__p_starttime
        val now = alloc<timeval>()
        gettimeofday(now.ptr, null)
        (now.tv_sec - started.tv_sec) * 1000L + (now.tv_usec - started.tv_usec) / 1000L
    }

    actual val dialogs: HostDialogs get() = SystemDialogs

    // Compose's own window loop paces the frames, at the display's refreshes.
    actual val frames: Pair<Long, Long>? get() = null

    /** The system keeps the window's own title bar here. */
    actual val controls: toolkit.ui.WindowControls? get() = null

    actual fun entitle(title: String) {
        mainWindow?.title = title
    }

    actual fun colourFrame(caption: androidx.compose.ui.graphics.Color, text: androidx.compose.ui.graphics.Color, border: androidx.compose.ui.graphics.Color) {}

    private var mainWindow: NSWindow? = null

    actual fun focusWindow() {
        mainWindow?.makeKeyWindow()
    }

    actual fun captureWindow(): Bitmap {
        val window = mainWindow ?: error("the window is not open yet")
        val number = window.windowNumber.toUInt()
        val cgImage = CGWindowListCreateImage(
            CGRectNull.readValue(),
            kCGWindowListOptionIncludingWindow,
            number,
            kCGWindowImageBoundsIgnoreFraming or kCGWindowImageBestResolution,
        ) ?: error("the window server gave no picture of window $number")
        try {
            val width = CGImageGetWidth(cgImage).toInt()
            val height = CGImageGetHeight(cgImage).toInt()
            check(width > 0 && height > 0) { "the window picture is ${width}x$height" }
            val pixels = ByteArray(width * height * 4)
            val colorSpace = CGColorSpaceCreateDeviceRGB() ?: error("CGColorSpaceCreateDeviceRGB failed")
            try {
                val bitmapInfo = kCGBitmapByteOrder32Little or CGImageAlphaInfo.kCGImageAlphaPremultipliedFirst.value
                pixels.usePinned { pinned ->
                    val ctx = CGBitmapContextCreate(
                        pinned.addressOf(0),
                        width.convert(),
                        height.convert(),
                        8u,
                        (width * 4).convert(),
                        colorSpace,
                        bitmapInfo,
                    ) ?: error("CGBitmapContextCreate failed")
                    try {
                        CGContextDrawImage(ctx, CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()), cgImage)
                    } finally {
                        CGContextRelease(ctx)
                    }
                }
            } finally {
                CGColorSpaceRelease(colorSpace)
            }
            val bitmap = Bitmap()
            val imageInfo = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
            bitmap.allocPixels(imageInfo)
            bitmap.installPixels(imageInfo, pixels, width * 4)
            bitmap.setImmutable()
            return bitmap
        } finally {
            CGImageRelease(cgImage)
        }
    }

    /** The window's delegate, held here: AppKit holds a window's delegate weakly. */
    private var closeAsks: CloseAsks? = null

    /** Compose's macOS window opens centred, [centred] or not. */
    actual fun window(title: String, size: DpSize, icon: Painter?, onCloseRequest: () -> Unit, ownCaption: Boolean, centred: Boolean, content: @Composable (quit: () -> Unit) -> Unit) {
        val application = NSApplication.sharedApplication
        application.setActivationPolicy(NSApplicationActivationPolicy.NSApplicationActivationPolicyRegular)
        val delegate = LastWindowEnds(onCloseRequest)
        application.delegate = delegate
        val quit = {
            delegate.ending = true
            application.terminate(null)
        }
        // The window's close button asks as Quit does, and the window stays until the program ends.
        val closing = CloseAsks(onCloseRequest)
        closeAsks = closing
        val ui = CoroutineScope(Dispatchers.Main)
        // macOS shows no window's icon: the Dock shows the app's bundle's, as for the JVM host's windows. So no [icon].
        Window(title, size) {
            DisposableEffect(window) {
                mainWindow = window
                window.delegate = closing
                onDispose {
                    if (mainWindow === window) mainWindow = null
                    window.delegate = null
                }
            }
            val parent = androidx.compose.runtime.remember(window) { { window.contentView?.objcPtr()?.toLong() ?: 0L } }
            androidx.compose.runtime.CompositionLocalProvider(LocalEditorParent provides parent) { IdlePrefetched(ui) { content(quit) } }
        }
        application.activateIgnoringOtherApps(true)
        application.run()
    }
}

/** The program ends as its window closes; Quit from the system's menu asks first ([onQuitAsked]), ending once told to. */
private class LastWindowEnds(private val onQuitAsked: () -> Unit) : NSObject(), NSApplicationDelegateProtocol {
    /** Whether the program said it ends: Quit then ends it at once. */
    var ending = false

    override fun applicationShouldTerminateAfterLastWindowClosed(sender: NSApplication): Boolean = true

    override fun applicationShouldTerminate(sender: NSApplication): NSApplicationTerminateReply {
        if (ending) return NSTerminateNow
        onQuitAsked()
        return NSTerminateCancel
    }
}

/** A window whose close button asks the program ([onCloseRequest]) rather than closing: Quit's path, as on Linux and Windows. */
internal class CloseAsks(private val onCloseRequest: () -> Unit) : NSObject(), NSWindowDelegateProtocol {
    override fun windowShouldClose(sender: NSWindow): Boolean {
        onCloseRequest()
        return false
    }
}
