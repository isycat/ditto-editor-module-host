@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.window.Window
import com.isycat.editormodule.host.HostDialogs
import kotlinx.cinterop.CValue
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import platform.AppKit.NSApplication
import platform.AppKit.NSApplicationActivationPolicy
import platform.AppKit.NSApplicationDelegateProtocol
import platform.AppKit.NSApplicationTerminateReply
import platform.AppKit.NSEvent
import platform.AppKit.NSEventTypeApplicationDefined
import platform.AppKit.NSTerminateCancel
import platform.AppKit.NSTerminateNow
import platform.AppKit.NSScreen
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowAbove
import platform.AppKit.NSWindowStyleMaskClosable
import platform.AppKit.NSWindowStyleMaskFullSizeContentView
import platform.AppKit.NSWindowStyleMaskMiniaturizable
import platform.AppKit.NSWindowStyleMaskResizable
import platform.AppKit.NSWindowStyleMaskTitled
import platform.AppKit.NSWindowDelegateProtocol
import platform.AppKit.postEvent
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
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGRect
import platform.Foundation.NSNumber
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSZeroPoint
import kotlin.math.roundToInt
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

    actual val dialogs: HostDialogs get() = WindowDialogs

    // Compose's own window loop paces the frames, at the display's refreshes.
    actual val frames: Pair<Long, Long>? get() = null

    /** The main window's title bar, the system's or the program's own. */
    private var caption: MacCaption? = null

    /** Where the bar is the program's own, the system's buttons stay on it. */
    actual val controls: toolkit.ui.WindowControls? get() = caption?.takeIf { it.own }

    actual fun entitle(title: String) {
        mainWindow?.title = title
    }

    actual fun colourFrame(caption: androidx.compose.ui.graphics.Color, text: androidx.compose.ui.graphics.Color, border: androidx.compose.ui.graphics.Color) {
        // The system draws its bar, its buttons and the window's edge light or dark, and in no colour given.
        this.caption?.window?.dress(caption)
    }

    actual suspend fun answers(): Boolean {
        val asked = CoroutineScope(mainThread).launch {}
        return (kotlinx.coroutines.withTimeoutOrNull(1000) { asked.join() } != null).also { if (!it) asked.cancel() }
    }

    actual val mainThread: kotlinx.coroutines.CoroutineDispatcher get() = Dispatchers.Main

    actual fun captionControls(): toolkit.ui.WindowControls? = caption

    private var mainWindow: NSWindow? = null

    /** Where the window stood before it was last zoomed: AppKit keeps the place it goes back to for itself. */
    internal var unzoomed: Bounds? = null

    /** The first screen's height, which AppKit counts places up from the bottom of. */
    private fun desktopHeight(): Double = (NSScreen.screens.firstOrNull() as NSScreen?)?.frame?.useContents { size.height } ?: 0.0

    private fun bounds(rect: CValue<CGRect>): Bounds = rect.useContents {
        Bounds(origin.x.roundToInt(), (desktopHeight() - origin.y - size.height).roundToInt(), size.width.roundToInt(), size.height.roundToInt())
    }

    private fun rect(bounds: Bounds): CValue<CGRect> =
        CGRectMake(bounds.x.toDouble(), desktopHeight() - bounds.y - bounds.height, bounds.width.toDouble(), bounds.height.toDouble())

    /** Where [window] stands, its frame included. */
    internal fun standing(window: NSWindow): Bounds = bounds(window.frame)

    private fun visible(screen: NSScreen): Bounds = bounds(screen.visibleFrame)

    actual fun place(): WindowPlace? {
        val window = mainWindow ?: return null
        val zoomed = window.zoomed
        val at = if (zoomed) unzoomed ?: standing(window) else standing(window)
        return WindowPlace(at.x, at.y, at.width, at.height, zoomed)
    }

    private fun after(window: NSWindow, change: WindowChange): Bounds {
        val area = (window.screen ?: NSScreen.mainScreen)?.let(::visible) ?: standing(window)
        // The size asked for is in device pixels, the desktop in points.
        val scale = window.backingScaleFactor
        val content = window.content(window.frame, change.ownCaption).useContents { size.height }
        val title = (window.frame.useContents { size.height } - content).roundToInt()
        val points = WindowChange((change.width / scale).roundToInt(), (change.height / scale).roundToInt(), change.place, change.ownCaption, change.centred)
        val now = if (window.zoomed) unzoomed ?: standing(window) else standing(window)
        return points.bounds(NSScreen.screens.map { visible(it as NSScreen) }, area, now, 0, title)
    }

    actual fun placeAfter(change: WindowChange): WindowPlace? = mainWindow?.let { after(it, change).place(change.maximised) }

    actual fun contentSize(change: WindowChange): IntSize {
        val window = mainWindow ?: return IntSize(change.width, change.height)
        val to = after(window, change)
        // Zoomed, a window fills the screen it is most on.
        val outer = if (change.maximised) NSScreen.screens.map { visible(it as NSScreen) }.maxByOrNull { it.shared(to) } ?: to else to
        val scale = window.backingScaleFactor
        return window.content(rect(outer), change.ownCaption).useContents { IntSize((size.width * scale).roundToInt(), (size.height * scale).roundToInt()) }
    }

    /** Of the window, its frame [frame], what its content has: all of it where the title bar is [own], the program's. */
    private fun NSWindow.content(frame: CValue<CGRect>, own: Boolean): CValue<CGRect> =
        if (own) frame else NSWindow.contentRectForFrameRect(frame, styleMask and NSWindowStyleMaskFullSizeContentView.inv())

    private fun Bounds.shared(other: Bounds): Long =
        (minOf(x + width, other.x + other.width) - maxOf(x, other.x)).coerceAtLeast(0).toLong() *
            (minOf(y + height, other.y + other.height) - maxOf(y, other.y)).coerceAtLeast(0)

    actual suspend fun change(change: WindowChange, step: (String) -> Unit) {
        put(mainWindow ?: return, change)
    }

    private fun put(window: NSWindow, change: WindowChange) {
        val to = after(window, change)
        caption?.own(change.ownCaption)
        window.setFrame(rect(to), display = !change.maximised)
        unzoomed = to
        if (change.maximised) zoomAtOnce(window)
    }

    /** Zooms [window] where it is not: AppKit animates a zoom, over a time it reads from the defaults, and this one is to be over at once. */
    private fun zoomAtOnce(window: NSWindow) {
        if (window.zoomed) return
        val defaults = NSUserDefaults.standardUserDefaults
        val before = defaults.objectForKey(RESIZE_TIME)
        defaults.setObject(NSNumber(double = 0.001), forKey = RESIZE_TIME)
        window.zoom(null)
        if (before == null) defaults.removeObjectForKey(RESIZE_TIME) else defaults.setObject(before, forKey = RESIZE_TIME)
    }

    /** How far from the main window's place one beside it opens that has none of its own yet. */
    private const val STEP = 32

    /** Whether the window was taken off the screen and stays open: the last window going then ends nothing. */
    internal var hidden = false
        private set

    actual suspend fun show(visible: Boolean) {
        val window = mainWindow ?: return
        if (visible != hidden) return
        hidden = !visible
        if (visible) {
            window.makeKeyAndOrderFront(null)
            NSApplication.sharedApplication.activateIgnoringOtherApps(true)
        } else {
            window.orderOut(null)
        }
    }

    /** Whether AppKit has the window on the screen: for tests of [show]. */
    internal val onScreen: Boolean get() = mainWindow?.visible == true

    private const val RESIZE_TIME = "NSWindowResizeTime"

    actual fun focusWindow() {
        mainWindow?.makeKeyWindow()
    }

    actual fun captureWindow(): Bitmap = capture(mainWindow ?: error("the window is not open yet"))

    /** AppKit gives a window its input whatever dialog is over it: what the window draws takes it there ([NativeDialogs.Blocking]). */
    actual fun takesInput(takes: Boolean) {}

    /** The windows but the main one that closed, for the next ones: Compose's own window on macOS cannot be let go of. */
    private val closed = ArrayList<MacWindow>()

    actual fun dialog(look: DialogLook, over: OtherWindow?, onCloseRequest: () -> Unit, content: @Composable () -> Unit): OtherWindow {
        val dialog = closed.removeLastOrNull() ?: MacWindow()
        dialog.open(look, (over as? MacWindow)?.window ?: mainWindow, onCloseRequest, content)
        return dialog
    }

    actual fun beside(look: BesideLook, onCloseRequest: () -> Unit, content: @Composable (toolkit.ui.WindowControls?) -> Unit): OtherWindow {
        val window = closed.removeLastOrNull() ?: MacWindow()
        window.open(look, onCloseRequest) { content(window.controls) }
        return window
    }

    actual fun mainParent(): Long = mainWindow?.contentView?.objcPtr()?.toLong() ?: 0L

    actual fun raiseWindow() {
        mainWindow?.makeKeyAndOrderFront(null)
    }

    /** A window but the main one: Compose's own on AppKit; a dialog's is a child of the window it is over, which keeps it in front of that. */
    private class MacWindow : OtherWindow {
        private var shown: (@Composable () -> Unit)? by mutableStateOf(null)
        private var onCloseRequest: () -> Unit = {}

        /** Held here: AppKit holds a window's delegate weakly. */
        private val asks = object : NSObject(), NSWindowDelegateProtocol {
            override fun windowShouldClose(sender: NSWindow): Boolean {
                onCloseRequest()
                return false
            }

            override fun windowShouldZoom(window: NSWindow, toFrame: CValue<CGRect>): Boolean {
                if (!window.zoomed) usual = standing(window)
                return true
            }
        }
        var window: NSWindow? = null
            private set

        private var caption: MacCaption? = null

        /** Where its title bar is the program's own. */
        val controls: toolkit.ui.WindowControls? get() = caption?.takeIf { ownCaption }
        private var ownCaption = false

        /** Where it stood before it was last zoomed. */
        private var usual: Bounds? = null

        fun open(look: DialogLook, over: NSWindow?, onCloseRequest: () -> Unit, content: @Composable () -> Unit) {
            ownCaption = false
            val window = opened(look.title, look.size, look.caption, if (look.resizable) NSWindowStyleMaskResizable else 0uL, onCloseRequest, content)
            // In points, as the desktop is, its title bar included; in the middle of the window it is over, clear of the menu bar and the Dock.
            val area = (over?.screen ?: NSScreen.mainScreen)?.let(::visible) ?: standing(window)
            val width = look.size.width.value.roundToInt()
            val height = look.size.height.value.roundToInt()
            window.setFrame(rect((over?.let(::standing) ?: area).dialog(width, height, area)), display = false)
            over?.addChildWindow(window, NSWindowAbove)
            window.makeKeyAndOrderFront(null)
        }

        /** Opens it beside the main window, where [look] says or else a step down and right of that. */
        fun open(look: BesideLook, onCloseRequest: () -> Unit, content: @Composable () -> Unit) {
            ownCaption = look.ownCaption
            val window = opened(look.title, look.size, look.caption, NSWindowStyleMaskResizable or NSWindowStyleMaskMiniaturizable, onCloseRequest, content)
            val area = (mainWindow?.screen ?: NSScreen.mainScreen)?.let(::visible) ?: standing(window)
            val size = look.sized(1f)
            val screens = NSScreen.screens.map { it as NSScreen }
            val to = look.bounds(1f, screens.map(::visible)) { at -> (screens.find { bounds(it.frame).on(Bounds(at.x, at.y, 1, 1)) != null })?.let(::visible) ?: area }
                ?: (mainWindow?.let(::standing) ?: area).let { it.copy(x = it.x + STEP, y = it.y + STEP) }.dialog(size.width, size.height, area)
            window.setFrame(rect(to), display = false)
            usual = to
            if (look.maximised) zoomAtOnce(window)
            window.makeKeyAndOrderFront(null)
        }

        /** The window, titled [title] and showing [content], with a title bar and a close button and what else [style] says, not yet placed. */
        private fun opened(title: String, size: DpSize, caption: androidx.compose.ui.graphics.Color, style: ULong, onCloseRequest: () -> Unit, content: @Composable () -> Unit): NSWindow {
            usual = null
            this.onCloseRequest = onCloseRequest
            shown = content
            if (window == null) {
                val ui = CoroutineScope(Dispatchers.Main)
                Window(title, size) {
                    androidx.compose.runtime.remember(window) {
                        this@MacWindow.window = window
                        this@MacWindow.caption = MacCaption(window)
                        // Compose has it on the screen already: unseen until its content is on it.
                        window.alphaValue = 0.0
                        window.delegate = asks
                    }
                    shown?.let { content ->
                        key(content) {
                            IdlePrefetched(ui) { content() }
                            LaunchedEffect(Unit) {
                                // The first frame composes what it shows, the second is after that is drawn.
                                repeat(2) { withFrameNanos {} }
                                window.alphaValue = 1.0
                            }
                        }
                    }
                }
            }
            val window = checkNotNull(window) { "the window's content was not composed as it opened" }
            window.title = title
            window.styleMask = NSWindowStyleMaskTitled or NSWindowStyleMaskClosable or style
            this.caption?.own(ownCaption)
            window.dress(caption)
            return window
        }

        override val parent: Long get() = window?.contentView?.objcPtr()?.toLong() ?: 0L

        override fun entitle(title: String) {
            window?.title = title
        }

        override fun takesInput(takes: Boolean) {}

        override fun raise() {
            window?.makeKeyAndOrderFront(null)
        }

        override fun capture(): Bitmap = capture(checkNotNull(window))

        override fun place(): WindowPlace? = window?.let { ((if (it.zoomed) usual else null) ?: standing(it)).place(it.zoomed) }

        override fun close() {
            val window = window ?: return
            window.alphaValue = 0.0
            window.parentWindow?.removeChildWindow(window)
            window.orderOut(null)
            shown = null
            onCloseRequest = {}
            closed += this
        }
    }

    private fun capture(window: NSWindow): Bitmap {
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

    /** Compose's macOS window opens centred, [centred] or not; given a [place], it goes there before its first frame. */
    actual fun window(title: String, size: DpSize, icon: Painter?, onCloseRequest: () -> Unit, ownCaption: Boolean, centred: Boolean, place: WindowPlace?, made: () -> Unit, systemEnd: SystemEnd, openGlAfter: Job?, content: @Composable (quit: () -> Unit) -> Unit) {
        val application = NSApplication.sharedApplication
        application.setActivationPolicy(NSApplicationActivationPolicy.NSApplicationActivationPolicyRegular)
        // One that ran before in this process may have closed hidden.
        hidden = false
        val delegate = LastWindowEnds(onCloseRequest, systemEnd)
        application.delegate = delegate
        val ui = CoroutineScope(Dispatchers.Main)
        var ending: Job? = null
        // Not by terminate, which ends the process there and then: what the program does once its window closed would never run.
        val quit = {
            NativeDialogs.end()
            delegate.ending = true
            if (ending == null) ending = ui.launch { stopLoop(application) }
        }
        MacSystemEnd.listen(systemEnd, quit)
        // The window's close button asks as Quit does, and the window stays until the program ends.
        val closing = CloseAsks(onCloseRequest)
        closeAsks = closing
        // macOS shows no window's icon: the Dock shows the app's bundle's, as for the JVM host's windows. So no [icon].
        Window(title, size) {
            androidx.compose.runtime.remember(window) {
                caption = MacCaption(window).also { it.own(ownCaption) }
                place?.let { put(window, WindowChange(0, 0, it, ownCaption, centred)) }
                // Compose has it on the screen already, where it is not to be seen blank however long [made] takes.
                window.alphaValue = 0.0
                made()
                window.alphaValue = 1.0
            }
            DisposableEffect(window) {
                mainWindow = window
                window.delegate = closing
                onDispose {
                    if (mainWindow === window) {
                        mainWindow = null
                        caption?.end()
                        caption = null
                    }
                    window.delegate = null
                }
            }
            val parent = androidx.compose.runtime.remember(window) { { window.contentView?.objcPtr()?.toLong() ?: 0L } }
            OfWindow(parent) { IdlePrefetched(ui) { content(quit) } }
        }
        application.activateIgnoringOtherApps(true)
        application.run()
        ending?.cancel()
        mainWindow?.orderOut(null)
    }

    /**
     * Has [application]'s event loop return, on the main thread, until it did: a loop sees that it is to stop only after an
     * event, so one is posted, and one loop inside another, as a system panel's, takes the first stop for itself.
     */
    private suspend fun stopLoop(application: NSApplication) {
        while (true) {
            application.stop(null)
            NSEvent.otherEventWithType(NSEventTypeApplicationDefined, NSZeroPoint.readValue(), 0u, 0.0, 0, null, 0, 0, 0)
                ?.let { application.postEvent(it, atStart = true) }
            delay(50)
        }
    }
}

/**
 * The program ends as its window closes; Quit from the system's menu asks first ([onQuitAsked]), ending once told to. At a
 * log-off or shutdown it ends at once, told so ([systemEnd]), unless it holds that up or never said what it does then.
 */
internal class LastWindowEnds(private val onQuitAsked: () -> Unit, private val systemEnd: SystemEnd, private val sessionEnds: () -> Boolean = MacSystemEnd::sessionEnds) : NSObject(), NSApplicationDelegateProtocol {
    /** Whether the program said it ends, as it does in a moment by itself: Quit is not asked about again, and the session's end not held up. */
    var ending = false

    override fun applicationShouldTerminateAfterLastWindowClosed(sender: NSApplication): Boolean = !NativeDesktop.hidden

    override fun applicationShouldTerminate(sender: NSApplication): NSApplicationTerminateReply {
        if (ending) return if (sessionEnds()) NSTerminateNow else NSTerminateCancel
        if (sessionEnds() && systemEnd.heard && systemEnd.holds() == null) {
            systemEnd.now()
            return NSTerminateNow
        }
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

    override fun windowShouldZoom(window: NSWindow, toFrame: CValue<CGRect>): Boolean {
        if (!window.zoomed) NativeDesktop.unzoomed = NativeDesktop.standing(window)
        return true
    }
}
