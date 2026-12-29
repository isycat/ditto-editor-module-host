@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.windowsAppId
import com.isycat.editormodule.host.HostDialogs
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.get
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.toKString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import platform.posix.sysconf
import platform.posix._SC_CLK_TCK
import platform.posix.PATH_MAX
import platform.posix.getcwd
import toolkit.files.FilePath
import toolkit.files.programWindowClass
import com.isycat.editormodule.frame.x11.toolkit_x11_capture
import com.isycat.editormodule.frame.x11.toolkit_x11_capture_free
import com.isycat.editormodule.frame.x11.toolkit_x11_capture_window
import com.isycat.editormodule.frame.x11.toolkit_x11_desktop
import com.isycat.editormodule.frame.x11.toolkit_x11_dialog
import com.isycat.editormodule.frame.x11.toolkit_x11_entitle
import com.isycat.editormodule.frame.x11.toolkit_x11_entitle_new
import com.isycat.editormodule.frame.x11.toolkit_x11_monitor
import com.isycat.editormodule.frame.x11.toolkit_x11_monitor_at
import com.isycat.editormodule.frame.x11.toolkit_x11_front
import com.isycat.editormodule.frame.x11.toolkit_x11_hide
import com.isycat.editormodule.frame.x11.toolkit_x11_keep_no_more
import com.isycat.editormodule.frame.x11.toolkit_x11_keep_whole
import com.isycat.editormodule.frame.x11.toolkit_x11_kept
import com.isycat.editormodule.frame.x11.toolkit_x11_on_screen
import com.isycat.editormodule.frame.x11.toolkit_x11_open
import com.isycat.editormodule.frame.x11.toolkit_x11_put
import com.isycat.editormodule.frame.x11.toolkit_x11_scale
import com.isycat.editormodule.frame.x11.toolkit_x11_show
import com.isycat.editormodule.frame.x11.toolkit_x11_standing
import com.isycat.editormodule.frame.x11.toolkit_x11_stands
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/** Linux: an X11 window drawn with OpenGL (compose-native's Window), the portal's dialogs, and /proc's record of the process. */
internal actual object NativeDesktop {
    // /proc/self/stat's 22nd field is when the process started, in clock ticks since the system booted; /proc/uptime
    // says how long ago that was.
    actual fun workingDirectory(): FilePath? = memScoped {
        val buffer = allocArray<ByteVar>(PATH_MAX)
        getcwd(buffer, PATH_MAX.convert())?.toKString()?.let(FilePath::of)
    }

    actual fun millisSinceStart(): Long {
        val stat = procText("/proc/self/stat") ?: return -1
        val started = stat.substringAfterLast(')').trim().split(' ').getOrNull(19)?.toLongOrNull() ?: return -1
        val uptime = procText("/proc/uptime")?.substringBefore(' ')?.toDoubleOrNull() ?: return -1
        val ticks = sysconf(_SC_CLK_TCK).takeIf { it > 0 } ?: return -1
        return (uptime * 1000).toLong() - started * 1000 / ticks
    }

    actual val dialogs: HostDialogs get() = WindowDialogs

    private val windows = ComposeNativeFrames()

    actual val frames: Pair<Long, Long>? get() = windows.frames

    /** The window's own title bar, where its window manager's frame is off. */
    actual val controls: toolkit.ui.WindowControls? get() = titleBar?.takeIf { it.own }

    private val titleBar: X11TitleBar? get() = mainWindow?.let(X11TitleBar::of)

    actual fun entitle(title: String) {
        mainWindow?.entitled(title)
    }

    /** Titles an open window anew, where its title changed: Compose's own title, and the one in UTF-8 that desktops read. */
    private fun androidx.compose.ui.window.NativeWindow.entitled(to: String) {
        if (!isOpen || title == to) return
        title = to
        toolkit_x11_entitle(id, to)
    }

    actual fun colourFrame(caption: androidx.compose.ui.graphics.Color, text: androidx.compose.ui.graphics.Color, border: androidx.compose.ui.graphics.Color) {}

    actual suspend fun answers(): Boolean {
        val asked = CoroutineScope(mainThread).launch {}
        return (kotlinx.coroutines.withTimeoutOrNull(1000) { asked.join() } != null).also { if (!it) asked.cancel() }
    }

    actual val mainThread: kotlinx.coroutines.CoroutineDispatcher get() = androidx.compose.ui.util.DesktopNativeMainThread.dispatcher

    actual fun captionControls(): toolkit.ui.WindowControls? = titleBar

    private var mainWindow: androidx.compose.ui.window.NativeWindow? = null

    /** The open window's id; 0 where none is, as the X server ends a program that asks it for a window that closed. */
    private val mainWindowId: ULong get() = mainWindow?.takeIf { it.isOpen }?.id ?: 0uL

    /** The window as it last stood when it was not maximised: X11 tells no window where it goes back to. */
    private var unmaximised: Standing? = null

    /** Where the window stands, as the X server and its window manager have it. */
    private class Standing(val content: Bounds, val frame: List<Int>, val area: Bounds, val screen: Bounds, val maximised: Boolean, val managed: Boolean) {
        val frameWidth get() = frame[0] + frame[1]
        val frameHeight get() = frame[2] + frame[3]
        val bounds get() = Bounds(content.x - frame[0], content.y - frame[2], content.width + frameWidth, content.height + frameHeight)
    }

    private fun standing(): Standing? = standing { toolkit_x11_stands(mainWindowId, it) }

    private fun standing(asked: (CPointer<toolkit_x11_standing>) -> Int): Standing? = memScoped {
        if (LinuxSystemEnd.displayLost) return null
        val read = alloc<toolkit_x11_standing>()
        if (asked(read.ptr) == 0) return null
        fun of(four: CPointer<IntVar>) = Bounds(four[0], four[1], four[2], four[3])
        Standing(
            Bounds(read.x, read.y, read.width, read.height), List(4) { read.frame[it] }, of(read.area), of(read.screen),
            read.maximised != 0, read.managed != 0,
        )
    }

    /** The open window, for a test to send keys to. */
    internal val mainId: ULong get() = mainWindowId

    /** Whether the X server has the window on the screen: for tests of [show]. */
    internal val onScreen: Boolean get() = toolkit_x11_on_screen(mainWindowId) != 0

    /** Whether a window manager runs, which alone maximises windows. */
    internal val managed: Boolean get() = standing()?.managed == true

    /** Where the window goes back to, while it is off the screen ([show]), where X11 forgets it. */
    private var hidden: WindowPlace? = null

    /** The size of its content there when not maximised: its window manager's frame went with it. */
    private var hiddenContent = IntSize.Zero

    actual suspend fun show(visible: Boolean) {
        if (!visible) {
            if (hidden != null) return
            val now = standing() ?: return
            hidden = place()
            hiddenContent = now.usual().content.let { IntSize(it.width, it.height) }
            toolkit_x11_hide(mainWindowId)
        } else {
            val to = hidden ?: return
            toolkit_x11_show(mainWindowId, to.x, to.y, hiddenContent.width, hiddenContent.height, if (to.maximised) 1 else 0)
            hidden = null
        }
    }

    actual fun place(): WindowPlace? {
        hidden?.let { return it }
        // The X server gone, as a program ends with it: where it last was.
        if (LinuxSystemEnd.displayLost) return known
        val now = standing() ?: return null
        return now.place().also { known = it }
    }

    private fun Standing.place(): WindowPlace {
        val at = if (maximised) unmaximised?.bounds ?: bounds else bounds
        return WindowPlace(at.x, at.y, at.width, at.height, maximised)
    }

    /** Where the window stood when last looked at. */
    private var known: WindowPlace? = null

    /** This window as it stands when not maximised: a maximised one has less of a frame. */
    private fun Standing.usual(): Standing = if (maximised) unmaximised ?: this else this

    /** The window manager's frame around the window once it has [ownCaption] or not: none, the one it has, or the desktop's usual one. */
    private fun Standing.frameWith(ownCaption: Boolean): List<Int> {
        val own = controls != null
        return when {
            ownCaption && (own || titleBar != null) -> NO_FRAME
            own -> standing(::toolkit_x11_desktop)?.frame ?: NO_FRAME
            else -> usual().frame
        }
    }

    private fun Standing.after(change: WindowChange, frame: List<Int>): Bounds =
        change.bounds(listOf(screen), area, usual().bounds, frame[0] + frame[1], frame[2] + frame[3])

    actual fun placeAfter(change: WindowChange): WindowPlace? =
        standing()?.let { it.after(change, it.frameWith(change.ownCaption)).place(change.maximised && it.managed) }

    actual fun contentSize(change: WindowChange): IntSize {
        val now = standing() ?: return IntSize(change.width, change.height)
        val frame = now.frameWith(change.ownCaption)
        val outer = if (change.maximised && now.managed) now.area else now.after(change, frame)
        return IntSize(outer.width - frame[0] - frame[1], outer.height - frame[2] - frame[3])
    }

    actual suspend fun change(change: WindowChange, step: (String) -> Unit) {
        val before = standing() ?: return
        val frame = before.frameWith(change.ownCaption)
        val to = before.after(change, frame)
        val width = to.width - frame[0] - frame[1]
        val height = to.height - frame[2] - frame[3]
        val maximised = change.maximised && before.managed
        titleBar?.let { if (change.ownCaption) it.takeOff() else it.giveBack() }
        if (toolkit_x11_put(mainWindowId, to.x, to.y, width, height, if (maximised) 1 else 0) == 0) return
        unmaximised = Standing(Bounds(to.x + frame[0], to.y + frame[2], width, height), frame, before.area, before.screen, false, before.managed)
        // The window manager gives the size asked for, its own (a tiling one), or none: known by the size it has and keeps.
        val asked = TimeSource.Monotonic.markNow()
        var last = before.content
        var since = asked
        while (asked.elapsedNow() < GIVEN_WITHIN) {
            val now = standing() ?: return
            if (now.maximised == maximised && (maximised || (now.content.width == width && now.content.height == height))) return
            if (now.content != last) {
                last = now.content
                since = TimeSource.Monotonic.markNow()
            } else if (last != before.content && since.elapsedNow() > KEPT_FOR) return
            delay(2.milliseconds)
        }
    }

    /** How long the window manager has to place the window; and how long a size it was not asked for stands to be its last. */
    private val GIVEN_WITHIN = 300.milliseconds
    private val KEPT_FOR = 60.milliseconds

    actual fun focusWindow() {}

    actual fun mainParent(): Long = mainWindowId.toLong()

    actual fun raiseWindow() = toolkit_x11_front(mainWindowId)

    actual fun captureWindow(): Bitmap = capture(mainWindow)

    /** The X server gives a window its input whatever dialog is over it: what the window draws takes it there ([NativeDialogs.Blocking]). */
    actual fun takesInput(takes: Boolean) {
        if (takes) toolkit.ui.SystemFileDialogs.parent = "x11:" + mainWindowId.toString(16)
    }

    actual fun dialog(look: DialogLook, over: OtherWindow?, onCloseRequest: () -> Unit, content: @Composable () -> Unit): OtherWindow {
        val owner = (over as? X11Window)?.id ?: mainWindowId
        val scale = toolkit_x11_scale()
        // The size asked for is the whole window's: its content's is what its window manager's frame leaves.
        val desktop = standing(::toolkit_x11_desktop)
        val width = (look.size.width.value * scale).roundToInt() - (desktop?.frameWidth ?: 0)
        val height = (look.size.height.value * scale).roundToInt() - (desktop?.frameHeight ?: 0)
        val at = overOwner(owner, width + (desktop?.frameWidth ?: 0), height + (desktop?.frameHeight ?: 0))
        // Half a pixel over, as Compose rounds the size down to device pixels.
        val inside = DpSize(((width + 0.5f) / scale).dp, ((height + 0.5f) / scale).dp)
        val window = windows.beside(look.title, inside, look.icon, onCloseRequest, opened = {
            toolkit_x11_entitle_new(it.id, look.title)
            val dark = look.caption.luminance() < 0.5f
            toolkit_x11_dialog(it.id, owner, at.x, at.y, width, height, if (look.resizable) 0 else 1, if (dark) 1 else 0)
        }, content)
        return X11Window(window)
    }

    actual fun beside(look: BesideLook, onCloseRequest: () -> Unit, content: @Composable (toolkit.ui.WindowControls?) -> Unit): OtherWindow {
        val scale = toolkit_x11_scale()
        val desktop = desktop(look.ownCaption)
        val to = look.bounds(scale, listOfNotNull(desktop?.screen)) { at ->
            if (desktop == null) return@bounds null
            val monitor = monitor { toolkit_x11_monitor_at(at.x, at.y, it) }
            monitor.on(desktop.area) ?: monitor
        }
        // The size is the whole window's: its content's is what its window manager's frame leaves.
        val size = to?.let { IntSize(it.width, it.height) }
            ?: look.sized(scale).let { if (desktop == null) it else IntSize(minOf(it.width, desktop.area.width), minOf(it.height, desktop.area.height)) }
        val width = size.width - (desktop?.frameWidth ?: 0)
        val height = size.height - (desktop?.frameHeight ?: 0)
        val maximised = look.maximised && desktop?.managed == true
        val opens = desktop?.area?.takeIf { maximised }?.let { IntSize(it.width - desktop.frameWidth, it.height - desktop.frameHeight) } ?: IntSize(width, height)
        // Half a pixel over, as Compose rounds the size down to device pixels.
        val inside = DpSize(((opens.width + 0.5f) / scale).dp, ((opens.height + 0.5f) / scale).dp)
        // As it last stood when it was not maximised, as the main window's.
        var usual = if (to == null || desktop == null) null else {
            Standing(Bounds(to.x + desktop.frame[0], to.y + desktop.frame[2], width, height), desktop.frame, desktop.area, desktop.screen, false, desktop.managed)
        }
        var id = 0uL
        var bar: X11TitleBar? = null
        val window = windows.beside(look.title, inside, look.icon, onCloseRequest, opened = {
            id = it.id
            toolkit_x11_entitle_new(id, look.title)
            if (look.ownCaption) bar = X11TitleBar.of(it)?.takeIf { bar -> bar.takeOff(new = true) }
            // Else its window manager places it.
            if (to != null) toolkit_x11_open(id, to.x, to.y, width, height, if (maximised) 1 else 0)
        }) {
            WhenSettled { standing { read -> toolkit_x11_stands(id, read) }?.let { if (!it.maximised) usual = it } }
            ClosesWith(bar)
            // Its content composed anew, as it is once it has another window's locals, ended it with the first.
            androidx.compose.runtime.DisposableEffect(bar) {
                bar?.takeOff()
                onDispose {}
            }
            content(bar)
        }
        return X11Window(window) { usual }
    }

    /** Ends [bar] as the window's content goes, before the window does. */
    @Composable
    private fun ClosesWith(bar: X11TitleBar?) {
        androidx.compose.runtime.DisposableEffect(bar) { onDispose { bar?.closing() } }
    }

    /** How the desktop stands before a window opens on it, the frame its window manager is to put around one that draws its own title bar being none. */
    private fun desktop(ownCaption: Boolean): Standing? = standing(::toolkit_x11_desktop)?.let {
        if (ownCaption && X11TitleBar.supported) Standing(it.content, NO_FRAME, it.area, it.screen, it.maximised, it.managed) else it
    }

    private val NO_FRAME = List(4) { 0 }

    /** Runs [act] once each new size of the window settled, as the window manager says it is maximised only after giving it the size. */
    @Composable
    private fun WhenSettled(act: () -> Unit) {
        val size = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
        androidx.compose.runtime.LaunchedEffect(size) {
            delay(250.milliseconds)
            act()
        }
    }

    /** Where a dialog [width] by [height] with its frame opens over [owner]. */
    private fun overOwner(owner: ULong, width: Int, height: Int): Bounds {
        val stands = standing { toolkit_x11_stands(owner, it) } ?: return Bounds(0, 0, width, height)
        val monitor = monitor { toolkit_x11_monitor(owner, it) }
        // The desktop's panels are told of all its monitors as one.
        return stands.bounds.dialog(width, height, monitor.on(stands.area) ?: monitor)
    }

    private fun monitor(asked: (CPointer<IntVar>) -> Unit): Bounds = memScoped {
        val on = allocArray<IntVar>(4)
        asked(on)
        Bounds(on[0], on[1], on[2], on[3])
    }

    private class X11Window(private val window: androidx.compose.ui.window.NativeWindow, private val usual: () -> Standing? = { null }) : OtherWindow {
        val id: ULong get() = if (window.isOpen) window.id else 0uL
        override val parent: Long get() = id.toLong()

        override fun entitle(title: String) {
            window.entitled(title)
        }

        override fun takesInput(takes: Boolean) {
            // The system's own dialogs belong to the window that asks for them.
            if (takes) toolkit.ui.SystemFileDialogs.parent = "x11:" + id.toString(16)
        }

        override fun raise() = toolkit_x11_front(id)

        override fun capture(): Bitmap = capture(window)

        /** Where it last was, once the X server is gone, as a program ends with it. */
        override fun place(): WindowPlace? {
            if (LinuxSystemEnd.displayLost) return known
            val now = standing { toolkit_x11_stands(id, it) } ?: return null
            return ((if (now.maximised) usual() else null) ?: now).bounds.place(now.maximised).also { known = it }
        }

        private var known: WindowPlace? = null

        override fun close() = window.close()
    }

    /** Covered by other windows or partly off the screen too: the server then keeps the whole of it while it draws once more. */
    private fun capture(window: androidx.compose.ui.window.NativeWindow?): Bitmap = memScoped {
        check(window != null && window.isOpen) { "the window is not open" }
        val kept = alloc<toolkit_x11_kept>()
        try {
            if (toolkit_x11_keep_whole(window.id, kept.ptr) != 0) window.drawAnew()
            capture(window.id)
        } finally {
            toolkit_x11_keep_no_more(kept.ptr)
        }
    }

    private fun capture(windowId: ULong): Bitmap = memScoped {
        val captured = alloc<toolkit_x11_capture>()
        captured.bgra = null
        captured.width = 0
        captured.height = 0
        try {
            check(toolkit_x11_capture_window(windowId, captured.ptr) != 0 && captured.bgra != null) {
                "could not read the window's pixels from X11"
            }
            val width = captured.width
            val height = captured.height
            val pixels = captured.bgra!!.readBytes(width * height * 4)
            val bitmap = Bitmap()
            val imageInfo = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
            bitmap.allocPixels(imageInfo)
            bitmap.installPixels(imageInfo, pixels, width * 4)
            bitmap.setImmutable()
            bitmap
        } finally {
            toolkit_x11_capture_free(captured.ptr)
        }
    }

    /** [centred] or not, the window manager places a new window: X11 takes a program's place for it only as a hint, and a person's own ([place]) as it is. */
    actual fun window(title: String, size: DpSize, icon: Painter?, onCloseRequest: () -> Unit, ownCaption: Boolean, centred: Boolean, place: WindowPlace?, made: () -> Unit, systemEnd: SystemEnd, openGlAfter: Job?, content: @Composable (quit: () -> Unit) -> Unit) {
        // Read by every window as it is made, the dialogs' too; a program that set its own keeps it.
        if (windowsAppId == null) windowsAppId = programWindowClass()
        val change = place?.let { WindowChange(0, 0, it, ownCaption, centred) }
        val remembered = change?.let { desktop(ownCaption)?.placed(it) }
        val opens = remembered?.opensAt(change.maximised)
        // Half a pixel over, as Compose rounds the size down to device pixels.
        val scale = toolkit_x11_scale()
        val sized = opens?.let { DpSize(((it.width + 0.5f) / scale).dp, ((it.height + 0.5f) / scale).dp) } ?: size
        windows.window(title, sized, icon, onCloseRequest, opened = {
            LinuxSystemEnd.listen(systemEnd, windows.quit)
            mainWindow = it
            toolkit_x11_entitle_new(it.id, title)
            // One that ran before in this process may have closed hidden.
            hidden = null
            if (ownCaption) titleBar?.takeOff(new = true)
            if (remembered != null && opens != null) {
                val at = remembered.bounds
                val content = remembered.content
                if (toolkit_x11_open(it.id, at.x, at.y, content.width, content.height, if (change.maximised && remembered.managed) 1 else 0) != 0) unmaximised = remembered
            }
            toolkit.ui.SystemFileDialogs.parent = "x11:" + it.id.toString(16)
            made()
        }) { quit ->
            WhenSettled {
                standing()?.let {
                    if (!it.maximised) unmaximised = it
                    known = it.place()
                }
            }
            ClosesWith(androidx.compose.runtime.remember { titleBar })
            content(quit)
        }
        LinuxSystemEnd.leave()
    }

    /** Where a window goes with [change] on a desktop that stands so, when not maximised. */
    private fun Standing.placed(change: WindowChange): Standing {
        val to = after(change, frame)
        return Standing(Bounds(to.x + frame[0], to.y + frame[2], to.width - frameWidth, to.height - frameHeight), frame, area, screen, false, managed)
    }

    /** The size its content first has, maximised or not. */
    private fun Standing.opensAt(maximised: Boolean): IntSize? =
        (if (maximised && managed) IntSize(area.width - frameWidth, area.height - frameHeight) else IntSize(content.width, content.height))
            .takeIf { it.width > 0 && it.height > 0 }

    private fun procText(path: String): String? {
        val file = platform.posix.fopen(path, "r") ?: return null
        try {
            return memScoped {
                val buffer = allocArray<ByteVar>(1024)
                platform.posix.fgets(buffer, 1024, file)?.toKString()
            }
        } finally {
            platform.posix.fclose(file)
        }
    }
}
