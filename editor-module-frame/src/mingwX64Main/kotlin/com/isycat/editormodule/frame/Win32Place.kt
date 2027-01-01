@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.editormodule.frame

import androidx.compose.ui.unit.IntSize
import kotlinx.cinterop.*
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker
import platform.windows.*
import kotlin.math.roundToInt

/** Where a Win32 window stands, and its becoming another ([OwnWindow.become]). */
internal object Win32Place {
    /** What the system puts around a window's content, its caption on: how far it reaches to each side. */
    private class Frame(val side: Int, val top: Int, val bottom: Int) {
        fun height(ownCaption: Boolean) = if (ownCaption) bottom else top + bottom
    }

    /** A monitor: all of it, and less its taskbar. */
    private class Screen(val all: Bounds, val work: Bounds)

    /** DWMWA_TRANSITIONS_FORCEDISABLED: no animation as the window is maximised or restored. */
    private const val TRANSITIONS_OFF = 3

    fun of(window: HWND): WindowPlace? = memScoped {
        val placement = alloc<WINDOWPLACEMENT>()
        placement.length = sizeOf<WINDOWPLACEMENT>().convert()
        if (GetWindowPlacement(window, placement.ptr) == 0) return null
        val minimised = IsIconic(window) != 0
        val maximised = IsZoomed(window) != 0 || (minimised && placement.flags.toInt() and WPF_RESTORETOMAXIMIZED != 0)
        val at = if (maximised || minimised) {
            val normal = bounds(placement.rcNormalPosition)
            val screen = screen(MonitorFromRect(placement.rcNormalPosition.ptr, MONITOR_DEFAULTTONEAREST.toUInt()))
            // A placement counts from its monitor's work area, not from the monitor's corner.
            normal.copy(x = normal.x + screen.work.x - screen.all.x, y = normal.y + screen.work.y - screen.all.y)
        } else {
            now(window)
        }
        WindowPlace(at.x, at.y, at.width, at.height, maximised)
    }

    fun contentSize(window: HWND, change: WindowChange): IntSize {
        val frame = frame(window)
        val to = after(window, change, frame)
        if (!change.maximised) return IntSize(to.width - 2 * frame.side, to.height - frame.height(change.ownCaption))
        // Maximised, a window's sides and bottom are past the screen's edges, and its caption alone is on it.
        val work = screenOf(to).work
        return IntSize(work.width, work.height - if (change.ownCaption) 0 else frame.top - frame.side)
    }

    /** Makes [window] what [change] says; [caption] takes its caption off or gives it back, as the system next measures its frame. */
    fun change(window: HWND, change: WindowChange, step: (String) -> Unit = {}, caption: () -> Unit) = memScoped {
        val to = after(window, change, frame(window))
        val still = SWP_NOZORDER or SWP_NOACTIVATE
        Win32TitleBar.attribute(window, TRANSITIONS_OFF, 1)
        try {
            caption()
            step("caption changed")
            // From the start of one of the compositor's frames, so that the change and the frame drawn in it fall in one.
            CompositorFrame.await()
            step("compositor's frame")
            val minimised = IsIconic(window) != 0
            if (change.maximised || minimised || IsZoomed(window) != 0) {
                val screen = screenOf(to)
                val placement = alloc<WINDOWPLACEMENT>()
                placement.length = sizeOf<WINDOWPLACEMENT>().convert()
                // Minimised by the person meanwhile, it stays so, and comes back as what it became.
                placement.flags = if (minimised && change.maximised) WPF_RESTORETOMAXIMIZED.toUInt() else 0u
                placement.showCmd = (if (minimised) SW_SHOWMINNOACTIVE else if (change.maximised) SW_SHOWMAXIMIZED else SW_SHOWNORMAL).toUInt()
                placement.rcNormalPosition.left = to.x - screen.work.x + screen.all.x
                placement.rcNormalPosition.top = to.y - screen.work.y + screen.all.y
                placement.rcNormalPosition.right = placement.rcNormalPosition.left + to.width
                placement.rcNormalPosition.bottom = placement.rcNormalPosition.top + to.height
                SetWindowPlacement(window, placement.ptr)
                // Its frame measured again where it kept its size.
                SetWindowPos(window, null, 0, 0, 0, 0, (still or SWP_NOMOVE or SWP_NOSIZE or SWP_FRAMECHANGED).toUInt())
            } else {
                SetWindowPos(window, null, to.x, to.y, to.width, to.height, (still or SWP_FRAMECHANGED).toUInt())
            }
            // Come to a monitor of another scale, it was given a size for that one: the place it was asked for counts.
            if (!change.maximised && !minimised && now(window) != to) SetWindowPos(window, null, to.x, to.y, to.width, to.height, still.toUInt())
        } finally {
            Win32TitleBar.attribute(window, TRANSITIONS_OFF, 0)
        }
    }

    /**
     * Has [window], made and not yet shown, open where [change] says. Its maximising waits until it is shown, still cloaked
     * and before its first frame: Windows shows one maximised at once, and Compose shows its own not maximised.
     */
    fun open(window: HWND, change: WindowChange) {
        val to = after(window, change)
        // Twice where it comes to a monitor of another scale, as in [change].
        repeat(2) { if (now(window) != to) SetWindowPos(window, null, to.x, to.y, to.width, to.height, (SWP_NOZORDER or SWP_NOACTIVATE).toUInt()) }
        if (change.maximised) Win32TitleBar.asFirstPainted(window) { change(window, change) {} }
    }

    /**
     * Has [window], made and not yet shown, open as a dialog over [owner], which it stays over and closes with: as large as
     * [look] says with its frame, in the middle of [owner] and whole on its screen, without the buttons a dialog lacks, its frame coloured.
     */
    fun dialog(window: HWND, owner: HWND?, look: DialogLook) {
        val lacks = WS_MINIMIZEBOX or WS_MAXIMIZEBOX or if (look.resizable) 0 else WS_THICKFRAME
        SetWindowLongPtrW(window, GWL_STYLE, (GetWindowLongPtrW(window, GWL_STYLE) and lacks.toLong().inv()) or WS_CLIPCHILDREN.toLong())
        owner?.let { SetWindowLongPtrW(window, GWLP_HWNDPARENT, it.rawValue.toLong()) }
        Win32TitleBar.colour(window, look.caption, look.text, look.border)
        val beside = owner ?: window
        val scale = Win32TitleBar.dpi(beside) / 96f
        val work = screen(MonitorFromWindow(beside, MONITOR_DEFAULTTONEAREST.toUInt())).work
        val width = (look.size.width.value * scale).roundToInt()
        val height = (look.size.height.value * scale).roundToInt()
        // A minimised window stands nowhere: the middle of its screen then.
        val stands = if (owner == null || IsIconic(owner) != 0) work else now(owner)
        val to = stands.dialog(width, height, work)
        // Twice where it comes to a monitor of another scale, as in [change].
        repeat(2) { SetWindowPos(window, null, to.x, to.y, to.width, to.height, (SWP_NOZORDER or SWP_NOACTIVATE or SWP_FRAMECHANGED).toUInt()) }
    }

    /** Has [window], made and not yet shown, open beside the main one, where [look] says or else where Windows put it. */
    fun beside(window: HWND, look: BesideLook) {
        val scale = Win32TitleBar.dpi(window) / 96f
        val place = look.place
        if (look.at == null && place != null) return open(window, WindowChange(0, 0, place, look.ownCaption, centred = false))
        val stands = now(window)
        val to = look.bounds(scale, emptyList()) { at -> screenOf(Bounds(at.x, at.y, 1, 1)).work } ?: look.sized(scale).let { Bounds(stands.x, stands.y, it.width, it.height) }
        // Twice where it comes to a monitor of another scale, as in [change].
        repeat(2) { if (now(window) != to) SetWindowPos(window, null, to.x, to.y, to.width, to.height, (SWP_NOZORDER or SWP_NOACTIVATE).toUInt()) }
    }

    /** Where [window] goes with [change], as it goes when not maximised. */
    fun after(window: HWND, change: WindowChange): Bounds = after(window, change, frame(window))

    private fun after(window: HWND, change: WindowChange, frame: Frame): Bounds = memScoped {
        val here = screen(MonitorFromWindow(window, MONITOR_DEFAULTTONEAREST.toUInt()))
        val screens = change.place?.let { place ->
            MonitorFromRect(rect(Bounds(place.x, place.y, place.width, place.height)).ptr, MONITOR_DEFAULTTONULL.toUInt())?.let { listOf(screen(it).work) }
        }.orEmpty()
        val placed = of(window)
        val now = if (placed == null) now(window) else Bounds(placed.x, placed.y, placed.width, placed.height)
        change.bounds(screens, here.work, now, 2 * frame.side, frame.height(change.ownCaption))
    }

    private fun now(window: HWND): Bounds = memScoped {
        val rect = alloc<RECT>()
        GetWindowRect(window, rect.ptr)
        bounds(rect)
    }

    private fun frame(window: HWND): Frame = memScoped {
        val rect = rect(Bounds(0, 0, 0, 0))
        val style = (GetWindowLongPtrW(window, GWL_STYLE) and (WS_MAXIMIZE or WS_MINIMIZE.toInt()).toLong().inv()).toUInt()
        val dpi = Win32TitleBar.dpi(window)
        val forDpi = GetProcAddress(GetModuleHandleW("user32.dll"), "AdjustWindowRectExForDpi")
            ?.reinterpret<CFunction<(CPointer<RECT>, UInt, Int, UInt, UInt) -> Int>>()
        if (forDpi != null) forDpi(rect.ptr, style, 0, 0u, dpi.toUInt()) else AdjustWindowRectEx(rect.ptr, style, 0, 0u)
        Frame(-rect.left, -rect.top, rect.bottom)
    }

    private fun screenOf(bounds: Bounds): Screen = memScoped { screen(MonitorFromRect(rect(bounds).ptr, MONITOR_DEFAULTTONEAREST.toUInt())) }

    private fun screen(monitor: HMONITOR?): Screen = memScoped {
        val info = alloc<MONITORINFO>()
        info.cbSize = sizeOf<MONITORINFO>().convert()
        check(GetMonitorInfoW(monitor, info.ptr) != 0) { "Windows tells nothing of the window's monitor: ${GetLastError()}" }
        Screen(bounds(info.rcMonitor), bounds(info.rcWork))
    }

    private fun bounds(rect: RECT) = Bounds(rect.left, rect.top, rect.right - rect.left, rect.bottom - rect.top)

    private fun MemScope.rect(bounds: Bounds): RECT = alloc<RECT>().apply {
        left = bounds.x
        top = bounds.y
        right = bounds.x + bounds.width
        bottom = bounds.y + bounds.height
    }
}

/**
 * The compositor's next frame (DwmFlush), which the main thread waits for before it shows or changes a window: for half a
 * second at most, as DwmFlush has no limit of its own and the window would stand still with it. On the main thread.
 */
@OptIn(kotlin.native.concurrent.ObsoleteWorkersApi::class)
internal object CompositorFrame {
    private val worker by lazy { Worker.start(name = "Compositor frame") }

    /** Set while no DwmFlush is out. */
    private val ended = CreateEventW(null, 1, 1, null) ?: error("CreateEventW failed: ${GetLastError()}")

    fun await() {
        // One that never came back is not waited for again.
        if (WaitForSingleObject(ended, 0u) != WAIT_OBJECT_0) return
        ResetEvent(ended)
        worker.execute(TransferMode.SAFE, { ended }) { ended ->
            DwmFlush()
            SetEvent(ended)
        }
        WaitForSingleObject(ended, LONGEST_MILLIS)
    }

    private const val LONGEST_MILLIS = 500u
}
