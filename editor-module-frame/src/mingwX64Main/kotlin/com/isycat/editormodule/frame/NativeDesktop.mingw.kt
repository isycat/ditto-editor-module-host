@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.window.windowsOpenGlAfter
import com.isycat.editormodule.host.HostDialogs
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toKString
import kotlinx.cinterop.toLong
import kotlinx.cinterop.value
import kotlinx.coroutines.Job
import platform.windows.BI_RGB
import platform.windows.BITMAPINFO
import platform.windows.CreateCompatibleDC
import platform.windows.CreateDIBSection
import platform.windows.DIB_RGB_COLORS
import platform.windows.DeleteDC
import platform.windows.DeleteObject
import platform.windows.FILETIME
import platform.windows.GWL_STYLE
import platform.windows.GetClientRect
import platform.windows.GetCurrentProcess
import platform.windows.GetDC
import platform.windows.GetFocus
import platform.windows.GetProcessTimes
import platform.windows.GetSystemTimeAsFileTime
import platform.windows.GetWindowLongPtrW
import platform.windows.HWND
import platform.windows.PrintWindow
import platform.windows.RECT
import platform.windows.ReleaseDC
import platform.windows.SelectObject
import platform.windows.SetFocus
import platform.windows.SetWindowLongPtrW
import platform.windows.WS_CLIPCHILDREN
import platform.windows.WCHARVar
import platform.windows.GetCurrentDirectoryW
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import toolkit.files.FilePath

/** Windows: a Win32 window drawn with OpenGL (compose-native's Window), the Common Item Dialogs, and the process's own record. */
internal actual object NativeDesktop {
    actual fun workingDirectory(): FilePath? = memScoped {
        // Windows' longest path, past MAX_PATH where long paths are on.
        val buffer = allocArray<WCHARVar>(32768)
        val length = GetCurrentDirectoryW(32768u, buffer)
        if (length == 0u || length >= 32768u) null else FilePath.of(buffer.toKString())
    }

    actual fun millisSinceStart(): Long = memScoped {
        val created = alloc<FILETIME>()
        val exited = alloc<FILETIME>()
        val kernel = alloc<FILETIME>()
        val user = alloc<FILETIME>()
        if (GetProcessTimes(GetCurrentProcess(), created.ptr, exited.ptr, kernel.ptr, user.ptr) == 0) return -1
        val now = alloc<FILETIME>()
        GetSystemTimeAsFileTime(now.ptr)
        // Both in 100-nanosecond steps since 1601.
        (ticks(now) - ticks(created)) / 10_000
    }

    actual val dialogs: HostDialogs get() = WindowDialogs

    private val windows = ComposeNativeFrames()

    actual val frames: Pair<Long, Long>? get() = windows.frames

    private var mainHwnd: HWND? = null

    actual fun window(title: String, size: DpSize, icon: Painter?, onCloseRequest: () -> Unit, ownCaption: Boolean, centred: Boolean, place: WindowPlace?, made: () -> Unit, systemEnd: SystemEnd, openGlAfter: Job?, content: @Composable (quit: () -> Unit) -> Unit) {
        // Every window asks it, the dialogs' too; a program that set its own keeps it.
        if (openGlAfter != null) windowsOpenGlAfter = openGlAfter
        windows.window(title, size, icon, onCloseRequest, opened = { window ->
            val hwnd = window.id.toLong().toCPointer<platform.windows.HWND__>()
            mainHwnd = hwnd
            captionOff = null
            // Clip child HWNDs (embedded JVM editors) so the parent's OpenGL swaps never paint over them and flicker.
            hwnd?.let { handle ->
                val style = GetWindowLongPtrW(handle, GWL_STYLE)
                if (style and WS_CLIPCHILDREN.toLong() == 0L) {
                    SetWindowLongPtrW(handle, GWL_STYLE, style or WS_CLIPCHILDREN.toLong())
                }
            }
            hwnd?.let { Win32SystemEnd.listen(it, systemEnd, onCloseRequest, windows.quit) }
            // Before it is shown: it stays hidden until its first frame.
            if (centred && place == null) hwnd?.let(::centre)
            toolkit.ui.SystemFileDialogs.owner = hwnd
            if (ownCaption) hwnd?.let { captionOff = Win32TitleBar.install(it) }
            if (place != null) hwnd?.let { Win32Place.open(it, WindowChange(0, 0, place, ownCaption, centred)) }
            made()
        }, content)
    }

    actual fun focusWindow() {
        mainHwnd?.let { if (GetFocus() != it) SetFocus(it) }
    }

    actual fun mainParent(): Long = mainHwnd.toLong()

    actual fun raiseWindow() {
        mainHwnd?.let(::front)
    }

    /** Before the program's other windows, back where it was from the taskbar, with the keyboard. */
    private fun front(hwnd: HWND) {
        if (platform.windows.IsIconic(hwnd) != 0) platform.windows.ShowWindow(hwnd, platform.windows.SW_RESTORE)
        platform.windows.SetForegroundWindow(hwnd)
        SetFocus(hwnd)
    }

    actual fun captureWindow(): Bitmap = capture(mainHwnd ?: error("the window is not open yet"))

    actual fun takesInput(takes: Boolean) {
        mainHwnd?.let { takesInput(it, takes) }
    }

    /** The system's own dialogs belong to the window that asks for them, the one that takes input. */
    private fun takesInput(hwnd: HWND, takes: Boolean) {
        platform.windows.EnableWindow(hwnd, if (takes) 1 else 0)
        if (takes) toolkit.ui.SystemFileDialogs.owner = hwnd
    }

    actual fun dialog(look: DialogLook, over: OtherWindow?, onCloseRequest: () -> Unit, content: @Composable () -> Unit): OtherWindow {
        val owner = (over as? Win32Window)?.hwnd ?: mainHwnd
        val window = windows.beside(look.title, look.size, look.icon, onCloseRequest, opened = { window ->
            window.id.toLong().toCPointer<platform.windows.HWND__>()?.let { Win32Place.dialog(it, owner, look) }
        }, content)
        return Win32Window(window)
    }

    actual fun beside(look: BesideLook, onCloseRequest: () -> Unit, content: @Composable (toolkit.ui.WindowControls?) -> Unit): OtherWindow {
        var controls: toolkit.ui.WindowControls? = null
        val window = windows.beside(look.title, look.size, look.icon, onCloseRequest, opened = { window ->
            window.id.toLong().toCPointer<platform.windows.HWND__>()?.let {
                SetWindowLongPtrW(it, GWL_STYLE, GetWindowLongPtrW(it, GWL_STYLE) or WS_CLIPCHILDREN.toLong())
                if (look.ownCaption) controls = Win32TitleBar.install(it)
                Win32TitleBar.colour(it, look.caption, look.text, look.border)
                Win32Place.beside(it, look)
            }
        }) { content(controls) }
        return Win32Window(window)
    }

    private class Win32Window(private val window: androidx.compose.ui.window.NativeWindow) : OtherWindow {
        val hwnd: HWND? get() = if (window.isOpen) window.id.toLong().toCPointer() else null
        override val parent: Long get() = if (window.isOpen) window.id.toLong() else 0L

        override fun entitle(title: String) {
            if (window.isOpen) window.title = title
        }

        override fun takesInput(takes: Boolean) {
            hwnd?.let { takesInput(it, takes) }
        }

        override fun raise() {
            hwnd?.let(::front)
        }

        override fun capture(): Bitmap = capture(hwnd ?: error("the dialog is closed"))

        override fun place(): WindowPlace? = hwnd?.let(Win32Place::of)

        override fun close() = window.close()
    }

    private fun capture(hwnd: HWND): Bitmap = memScoped {
        val rect = alloc<RECT>()
        check(GetClientRect(hwnd, rect.ptr) != 0) { "could not read window size" }
        val width = rect.right - rect.left
        val height = rect.bottom - rect.top
        check(width > 0 && height > 0) { "the window is ${width}x$height" }

        val screenDc = GetDC(null) ?: error("GetDC failed")
        val memDc = CreateCompatibleDC(screenDc)
        try {
            check(memDc != null) { "CreateCompatibleDC failed" }
            val info = alloc<BITMAPINFO>()
            info.bmiHeader.biSize = sizeOf<platform.windows.BITMAPINFOHEADER>().convert()
            info.bmiHeader.biWidth = width
            info.bmiHeader.biHeight = -height // top-down DIB
            info.bmiHeader.biPlanes = 1u
            info.bmiHeader.biBitCount = 32u
            info.bmiHeader.biCompression = BI_RGB.convert()
            val bitsPtr = alloc<COpaquePointerVar>()
            val dib = CreateDIBSection(screenDc, info.ptr, DIB_RGB_COLORS.convert(), bitsPtr.ptr, null, 0u)
            check(dib != null && bitsPtr.value != null) { "CreateDIBSection failed for ${width}x$height" }
            val previous = SelectObject(memDc, dib)
            try {
                // PW_CLIENTONLY (1) | PW_RENDERFULLCONTENT (2) = 3: captures OpenGL, Skia, dialogs, and embedded child surfaces.
                check(PrintWindow(hwnd, memDc, 3u) != 0) { "PrintWindow failed" }
                val totalBytes = width * height * 4
                val pixels = bitsPtr.value!!.readBytes(totalBytes)
                // PrintWindow leaves alpha byte undefined/zero on some surfaces; force opaque alpha for Skia.
                var i = 3
                while (i < pixels.size) {
                    pixels[i] = 0xFF.toByte()
                    i += 4
                }
                val bitmap = Bitmap()
                val imageInfo = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
                bitmap.allocPixels(imageInfo)
                bitmap.installPixels(imageInfo, pixels, width * 4)
                bitmap.setImmutable()
                bitmap
            } finally {
                SelectObject(memDc, previous)
                DeleteObject(dib)
            }
        } finally {
            if (memDc != null) DeleteDC(memDc)
            ReleaseDC(null, screenDc)
        }
    }

    /** Moves [hwnd] to the middle of the main screen's work area, its taskbar left out, as AWT centres a window. */
    private fun centre(hwnd: platform.windows.HWND) = memScoped {
        val area = alloc<platform.windows.RECT>()
        val outer = alloc<platform.windows.RECT>()
        if (platform.windows.SystemParametersInfoW(platform.windows.SPI_GETWORKAREA.toUInt(), 0u, area.ptr, 0u) == 0 || platform.windows.GetWindowRect(hwnd, outer.ptr) == 0) return@memScoped
        val width = outer.right - outer.left
        val height = outer.bottom - outer.top
        platform.windows.SetWindowPos(
            hwnd, null, area.left + (area.right - area.left - width) / 2, area.top + (area.bottom - area.top - height) / 2, 0, 0,
            (platform.windows.SWP_NOSIZE or platform.windows.SWP_NOZORDER or platform.windows.SWP_NOACTIVATE).toUInt(),
        )
    }

    // A message to the window, which every loop of messages on its thread answers, a modal dialog's and a move's too.
    actual suspend fun answers(): Boolean {
        val hwnd = mainHwnd ?: return true
        return platform.windows.SendMessageTimeoutW(hwnd, platform.windows.WM_NULL.toUInt(), 0u, 0, platform.windows.SMTO_NORMAL.toUInt(), 1000u, null) != 0L ||
            platform.windows.IsWindow(hwnd) == 0
    }

    actual val mainThread: kotlinx.coroutines.CoroutineDispatcher get() = androidx.compose.ui.util.DesktopNativeMainThread.dispatcher

    actual fun captionControls(): toolkit.ui.WindowControls? = mainHwnd?.let { Win32TitleBar.wrap(it) }

    actual fun place(): WindowPlace? = mainHwnd?.let(Win32Place::of)

    actual fun placeAfter(change: WindowChange): WindowPlace? = mainHwnd?.let { Win32Place.after(it, change).place(change.maximised) }

    actual fun contentSize(change: WindowChange): androidx.compose.ui.unit.IntSize =
        mainHwnd?.let { Win32Place.contentSize(it, change) } ?: androidx.compose.ui.unit.IntSize(change.width, change.height)

    actual suspend fun change(change: WindowChange, step: (String) -> Unit) {
        val hwnd = mainHwnd ?: return
        // The window draws within the change, as each size comes to it (WM_SIZE), so no size is seen without its frame.
        Win32Place.change(hwnd, change, step) { captionOff = if (change.ownCaption) Win32TitleBar.own(hwnd) else Win32TitleBar.giveBack(hwnd) }
    }

    actual suspend fun show(visible: Boolean) {
        val hwnd = mainHwnd ?: return
        if (!visible) {
            platform.windows.ShowWindow(hwnd, platform.windows.SW_HIDE)
            return
        }
        if (platform.windows.IsWindowVisible(hwnd) != 0) return
        // Cloaked until it has drawn again, as when it opened: what it showed before it was hidden may be gone.
        val cloaked = Win32TitleBar.attribute(hwnd, CLOAK, 1)
        val drawn = frames?.second
        try {
            platform.windows.ShowWindow(hwnd, if (platform.windows.IsIconic(hwnd) != 0) platform.windows.SW_RESTORE else platform.windows.SW_SHOW)
            platform.windows.InvalidateRect(hwnd, null, 0)
            val asked = kotlin.time.TimeSource.Monotonic.markNow()
            while (cloaked && frames?.second == drawn && asked.elapsedNow() < DRAWN_WITHIN) kotlinx.coroutines.delay(1)
            if (cloaked) platform.windows.DwmFlush()
        } finally {
            if (cloaked) Win32TitleBar.attribute(hwnd, CLOAK, 0)
        }
        if (platform.windows.IsWindowVisible(hwnd) != 0) platform.windows.SetForegroundWindow(hwnd)
    }

    /** Whether Windows has the window on the screen: for tests of [show]. */
    internal val onScreen: Boolean get() = mainHwnd?.let { platform.windows.IsWindowVisible(it) != 0 } == true

    /** DWMWA_CLOAK. */
    private const val CLOAK = 13

    /** How long a window shown again waits for its frame before it is seen without one. */
    private val DRAWN_WITHIN = kotlin.time.Duration.parse("500ms")

    private var captionOff: toolkit.ui.WindowControls? = null

    actual val controls: toolkit.ui.WindowControls? get() = captionOff

    actual fun entitle(title: String) = windows.entitle(title)

    actual fun colourFrame(caption: androidx.compose.ui.graphics.Color, text: androidx.compose.ui.graphics.Color, border: androidx.compose.ui.graphics.Color) {
        mainHwnd?.let { Win32TitleBar.colourOwn(it, caption, text, border) }
    }

    private fun ticks(time: FILETIME): Long = (time.dwHighDateTime.toLong() shl 32) or time.dwLowDateTime.toLong()
}
